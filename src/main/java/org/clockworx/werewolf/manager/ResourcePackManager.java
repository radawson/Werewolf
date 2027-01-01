package org.clockworx.werewolf.manager;

import java.net.URI;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.clockworx.werewolf.WerewolfPlugin;
import org.clockworx.werewolf.resource.ResourcePackSendPolicy;
import org.clockworx.werewolf.resource.ResourcePackSendPolicy.SessionState;
import org.clockworx.werewolf.resource.ResourcePackSendPolicy.Trigger;
import org.clockworx.werewolf.server.ResourcePackServer;

import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;

/**
 * Sends the Werewolf resource pack once per session and tracks client status
 * for this pack's UUID. Other plugins' packs stay on the client because
 * requests are sent with {@code replace(false)}.
 */
public class ResourcePackManager {

    private final WerewolfPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    /**
     * Creates a new ResourcePackManager.
     *
     * @param plugin The WerewolfPlugin instance.
     */
    public ResourcePackManager(WerewolfPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Sends the pack on join when it is configured.
     *
     * @param player The player who joined.
     */
    public void handleJoin(Player player) {
        apply(player, Trigger.JOIN);
    }

    /**
     * Sends the pack on transform only when this session still needs it.
     *
     * @param player The player being transformed.
     */
    public void handleTransform(Player player) {
        apply(player, Trigger.TRANSFORM);
    }

    /**
     * Drops per-player pack state when the player leaves.
     *
     * @param player The player who quit.
     */
    public void handleQuit(Player player) {
        if (player != null) {
            sessions.remove(player.getUniqueId());
        }
    }

    /**
     * Updates session state from a client status event for this pack.
     * Events for any other pack UUID are ignored.
     *
     * @param player The player the status belongs to.
     * @param packId Pack id from {@link PlayerResourcePackStatusEvent#getID()}.
     * @param status Client status.
     */
    public void handleStatus(Player player, UUID packId, PlayerResourcePackStatusEvent.Status status) {
        if (player == null || status == null || !player.isOnline()) {
            return;
        }
        PackSpec spec = resolvePack();
        UUID ownPackId = spec == null ? null : spec.packId;
        if (!ResourcePackSendPolicy.isOwnPack(packId, ownPackId)) {
            return;
        }

        // A status that arrives after quit must not recreate a session for the next login.
        Session session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        session.packId = ownPackId;
        session.url = spec.url;
        session.hash = spec.hashHex;
        session.state = ResourcePackSendPolicy.stateAfterClientStatus(status.name());
        plugin.debug("Resource pack status for " + player.getName() + ": " + status.name());
    }

    /**
     * After a reload, resend the pack to online players when the URL, hash, or required flag changed.
     */
    public void handleReload() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            apply(player, Trigger.RELOAD);
        }
    }

    /**
     * Clears tracked sessions, used on plugin disable.
     */
    public void clearSessions() {
        sessions.clear();
    }

    private void apply(Player player, Trigger trigger) {
        if (player == null || !player.isOnline()) {
            return;
        }

        PackSpec spec = resolvePack();
        boolean packConfigured = spec != null;
        Session session = sessions.get(player.getUniqueId());
        SessionState state = session == null ? SessionState.NONE : session.state;
        boolean required = plugin.getWerewolfConfig().isResourcePackRequired();
        boolean packChanged = packConfigured && session != null && session.wasSent()
            && (!Objects.equals(session.url, spec.url) || !Objects.equals(session.hash, spec.hashHex)
                || !Objects.equals(session.packId, spec.packId)
                || session.required != required);
        boolean retryAllowed = !required;

        if (!ResourcePackSendPolicy.shouldSend(packConfigured, state, packChanged, retryAllowed, trigger)) {
            return;
        }

        UUID previousPackId = session == null ? null : session.packId;
        if (!sendPack(player, spec)) {
            return;
        }

        if (previousPackId != null && spec != null && !previousPackId.equals(spec.packId)) {
            try {
                player.removeResourcePack(previousPackId);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING,
                    "Failed to remove the previous resource pack from player: " + player.getName(), e);
            }
        }
    }

    private boolean sendPack(Player player, PackSpec spec) {
        boolean required = plugin.getWerewolfConfig().isResourcePackRequired();
        try {
            ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(
                spec.packId, URI.create(spec.url), spec.hashHex);
            ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .required(required)
                .replace(false)
                .build();

            Session session = sessions.computeIfAbsent(player.getUniqueId(), id -> new Session());
            session.packId = spec.packId;
            session.url = spec.url;
            session.hash = spec.hashHex;
            session.required = required;
            session.state = SessionState.SENT;

            player.sendResourcePacks(request);

            if (required) {
                plugin.getLogger().info("Resource pack applied to " + player.getName() + " (required)");
            } else {
                plugin.getLogger().info("Resource pack applied to " + player.getName());
            }
            return true;
        } catch (Exception e) {
            Session session = sessions.get(player.getUniqueId());
            if (session != null) {
                session.state = SessionState.FAILED;
            }
            plugin.getLogger().log(Level.WARNING, "Failed to apply resource pack to player: " + player.getName(), e);
            return false;
        }
    }

    /**
     * Resolves the current pack URL, hash, and stable UUID.
     *
     * @return The pack spec, or null when no URL is configured.
     */
    PackSpec resolvePack() {
        String resourcePackUrl = null;
        String hash = null;
        byte[] hashBytes = null;

        ResourcePackServer server = plugin.getResourcePackServer();
        if (plugin.getWerewolfConfig().isResourcePackServerEnabled()
                && server != null && server.isStarted()) {
            String host = plugin.getWerewolfConfig().getResourcePackServerHost();
            resourcePackUrl = server.getResourcePackUrl(host);
            hash = server.getResourcePackHashHex();
            hashBytes = server.getResourcePackHash();
        }

        if (resourcePackUrl == null || resourcePackUrl.isEmpty()) {
            resourcePackUrl = plugin.getWerewolfConfig().getResourcePackUrl();
        }

        if (hash == null || hash.isEmpty()) {
            hash = plugin.getWerewolfConfig().getResourcePackHash();
        }

        if (resourcePackUrl == null || resourcePackUrl.isEmpty()) {
            return null;
        }

        // Adventure rejects a null hash. An empty string is the no-hash case:
        // the client downloads the pack and does not check a digest.
        String hashHex = "";
        if (hashBytes != null) {
            hashHex = toHex(hashBytes);
        } else if (hash != null && !hash.isBlank()) {
            hashHex = hash.toLowerCase();
        }
        if (!hashHex.isEmpty() && !isSha1Hex(hashHex)) {
            plugin.getLogger().warning("Ignoring resource pack hash that is not a 40-character SHA-1 hex string.");
            hashHex = "";
        }

        UUID packId = ResourcePackSendPolicy.packIdForUrl(resourcePackUrl);
        return new PackSpec(resourcePackUrl, hashHex, packId);
    }

    /**
     * Current pack identity used for sends and status filtering.
     *
     * @return This plugin's pack UUID, or null when no URL is configured.
     */
    public UUID getCurrentPackId() {
        PackSpec spec = resolvePack();
        return spec == null ? null : spec.packId;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    private static boolean isSha1Hex(String hash) {
        if (hash.length() != 40) {
            return false;
        }
        for (int i = 0; i < hash.length(); i++) {
            if (Character.digit(hash.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    static final class PackSpec {
        final String url;
        final String hashHex;
        final UUID packId;

        PackSpec(String url, String hashHex, UUID packId) {
            this.url = url;
            this.hashHex = hashHex;
            this.packId = packId;
        }
    }

    private static final class Session {
        private UUID packId;
        private String url;
        private String hash;
        private boolean required;
        private SessionState state = SessionState.NONE;

        private boolean wasSent() {
            return state != SessionState.NONE;
        }
    }
}
