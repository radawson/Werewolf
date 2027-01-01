package org.clockworx.werewolf.resource;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Decides when the Werewolf resource pack should be sent and whether a status
 * event belongs to this plugin's pack. Kept free of Bukkit types so the rules
 * can be unit-tested without a server.
 */
public final class ResourcePackSendPolicy {

    /**
     * Why a send is being considered.
     */
    public enum Trigger {
        /** Player joined the server. */
        JOIN,
        /** Werewolf transform or form toggle. */
        TRANSFORM,
        /** Configuration or pack identity was reloaded. */
        RELOAD
    }

    /**
     * Per-player pack progress for the current session.
     */
    public enum SessionState {
        /** The pack has not been sent this session. */
        NONE,
        /** The pack was sent and the client has not finished loading it. */
        SENT,
        /** The client reported that the pack loaded successfully. */
        LOADED,
        /** The client declined the pack or the download/reload failed. */
        FAILED
    }

    private ResourcePackSendPolicy() {
    }

    /**
     * Stable pack id derived from the download URL, matching previous sends.
     *
     * @param resourcePackUrl The pack URL.
     * @return The UUID used in {@code ResourcePackInfo}.
     */
    public static UUID packIdForUrl(String resourcePackUrl) {
        return UUID.nameUUIDFromBytes(resourcePackUrl.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param eventPackId Pack id from a status event, or null.
     * @param ownPackId This plugin's current pack id, or null.
     * @return True when the event is for this plugin's pack.
     */
    public static boolean isOwnPack(UUID eventPackId, UUID ownPackId) {
        return eventPackId != null && ownPackId != null && eventPackId.equals(ownPackId);
    }

    /**
     * Maps a {@code PlayerResourcePackStatusEvent.Status} name onto session state.
     *
     * @param statusName Status enum name, or null.
     * @return The session state after that client response.
     */
    public static SessionState stateAfterClientStatus(String statusName) {
        if (statusName == null) {
            return SessionState.SENT;
        }
        return switch (statusName) {
            case "SUCCESSFULLY_LOADED" -> SessionState.LOADED;
            case "ACCEPTED", "DOWNLOADED" -> SessionState.SENT;
            case "DECLINED", "FAILED_DOWNLOAD", "FAILED_RELOAD", "INVALID_URL", "DISCARDED" -> SessionState.FAILED;
            default -> SessionState.SENT;
        };
    }

    /**
     * Whether the pack should be sent for this player right now.
     *
     * @param packConfigured True when a pack URL is available.
     * @param state Current session state.
     * @param packChanged True when the URL or hash changed since the last send.
     * @param retryAllowed True when a decline or failure may be retried.
     * @param trigger Why a send is being considered.
     * @return True when the pack should be sent.
     */
    public static boolean shouldSend(
            boolean packConfigured,
            SessionState state,
            boolean packChanged,
            boolean retryAllowed,
            Trigger trigger) {
        if (!packConfigured || trigger == null) {
            return false;
        }
        if (packChanged) {
            return true;
        }
        SessionState current = state == null ? SessionState.NONE : state;
        return switch (current) {
            case LOADED, SENT -> false;
            case FAILED -> retryAllowed;
            case NONE -> trigger == Trigger.JOIN || trigger == Trigger.TRANSFORM || trigger == Trigger.RELOAD;
        };
    }
}
