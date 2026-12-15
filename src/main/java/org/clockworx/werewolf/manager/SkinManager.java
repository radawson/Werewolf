package org.clockworx.werewolf.manager;

import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.clockworx.werewolf.WerewolfPlugin;
import org.clockworx.werewolf.config.ConfigUpdater;
import org.clockworx.werewolf.entity.WerewolfPlayer;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;

/**
 * Manages werewolf skin changes using Paper API and texture values.
 * Loads skin textures from skins.yml (texture values from MineSkin.org).
 * Handles applying and removing werewolf skins from players.
 */
public class SkinManager {
    
    private final WerewolfPlugin plugin;
    private final Map<String, ProfileProperty> werewolfSkins;
    private FileConfiguration skinsConfig;
    
    /**
     * Creates a new SkinManager.
     *
     * @param plugin The WerewolfPlugin instance.
     */
    public SkinManager(WerewolfPlugin plugin) {
        this.plugin = plugin;
        this.werewolfSkins = new HashMap<>();
        this.skinsConfig = null;
        loadSkins();
    }
    
    /**
     * Loads werewolf skin textures from skins.yml.
     * Texture values should be obtained from MineSkin.org.
     */
    private void loadSkins() {
        File skinsFile = new File(plugin.getDataFolder(), "skins.yml");
        
        // Create default skins.yml if it doesn't exist. An existing file is kept, but
        // blank texture values (the bloodmoon placeholder, for example) are filled from
        // the bundled defaults so a server that already has skins.yml picks up new skins.
        if (!skinsFile.exists()) {
            plugin.saveResource("skins.yml", false);
            plugin.getLogger().info("Created default skins.yml.");
        } else {
            fillBlankSkinTextures(skinsFile);
        }
        
        // Load skins.yml
        skinsConfig = YamlConfiguration.loadConfiguration(skinsFile);
        ConfigurationSection skinsSection = skinsConfig.getConfigurationSection("skins");
        
        if (skinsSection == null) {
            plugin.getLogger().warning("No 'skins' section found in skins.yml. No skins will be loaded.");
            return;
        }
        
        int loadedCount = 0;
        for (String skinName : skinsSection.getKeys(false)) {
            ConfigurationSection skinSection = skinsSection.getConfigurationSection(skinName);
            if (skinSection != null) {
                String value = skinSection.getString("value", "");
                String signature = skinSection.getString("signature", "");
                
                if (value != null && !value.isEmpty()) {
                    // An empty signature is unsigned. Passing "" marks the property as signed
                    // (Paper treats any non-null signature as signed) and clients reject it.
                    String signed = (signature == null || signature.isBlank()) ? null : signature;
                    try {
                        ProfileProperty skinProperty = new ProfileProperty("textures", value, signed);
                        werewolfSkins.put(skinName.toLowerCase(), skinProperty);
                        loadedCount++;
                        plugin.getLogger().info("Loaded skin texture: " + skinName);
                    } catch (RuntimeException e) {
                        plugin.getLogger().log(Level.SEVERE, "Failed to load skin '" + skinName + "'", e);
                    }
                } else {
                    plugin.getLogger().warning("Skin '" + skinName + "' has no texture value. Skipping.");
                }
            }
        }
        
        if (loadedCount == 0) {
            plugin.getLogger().warning("No valid skin textures loaded from skins.yml. " +
                "Please add texture values from MineSkin.org to skins.yml");
        } else {
            plugin.getLogger().info("Loaded " + loadedCount + " werewolf skin texture(s).");
        }
    }
    
    /**
     * Applies a werewolf skin to a player.
     * Stores the original skin for later restoration.
     *
     * @param player The player to apply the skin to.
     * @param werewolfPlayer The WerewolfPlayer data.
     * @return True if the skin was applied successfully, false otherwise.
     */
    public boolean applySkin(Player player, WerewolfPlayer werewolfPlayer) {
        if (player == null || werewolfPlayer == null) {
            return false;
        }
        
        if (!plugin.getWerewolfConfig().isSkinChangeEnabled()) {
            return false;
        }
        
        try {
            // Get the player's current profile
            PlayerProfile profile = player.getPlayerProfile();
            
            // Store original skin if not already stored
            if (werewolfPlayer.getOriginalSkinValue() == null) {
                ProfileProperty textures = profile.getProperties().stream()
                    .filter(prop -> prop.getName().equals("textures"))
                    .findFirst()
                    .orElse(null);
                
                if (textures != null) {
                    werewolfPlayer.setOriginalSkinValue(textures.getValue());
                    werewolfPlayer.setOriginalSkinSignature(textures.getSignature());
                }
            }
            
            // Get the werewolf type and corresponding skin
            String skinType = werewolfPlayer.getWerewolfType().name().toLowerCase();
            ProfileProperty werewolfSkin = getWerewolfSkin(skinType);
            
            if (werewolfSkin != null) {
                // Remove existing textures property
                profile.getProperties().removeIf(prop -> prop.getName().equals("textures"));
                
                // Add the werewolf skin
                profile.getProperties().add(werewolfSkin);
                
                // Apply the updated profile
                player.setPlayerProfile(profile);

                // setPlayerProfile updates the profile data but does not re-render the skin
                // for online viewers; force a refresh so the transformation is actually visible.
                refreshPlayerSkin(player);

                // Apply resource pack if configured
                applyResourcePack(player);
                
                plugin.getLogger().info("Applied werewolf skin to player: " + player.getName());
                return true;
            } else {
                plugin.getLogger().warning("No werewolf skin found for type: " + skinType);
                return false;
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to apply werewolf skin to player: " + player.getName(), e);
            return false;
        }
    }
    
    /**
     * Removes the werewolf skin and restores the player's original skin.
     *
     * @param player The player to restore the skin for.
     * @param werewolfPlayer The WerewolfPlayer data.
     * @return True if the skin was restored successfully, false otherwise.
     */
    public boolean removeSkin(Player player, WerewolfPlayer werewolfPlayer) {
        if (player == null || werewolfPlayer == null) {
            return false;
        }
        
        try {
            // Get the player's current profile
            PlayerProfile profile = player.getPlayerProfile();
            
            // Remove werewolf skin textures
            profile.getProperties().removeIf(prop -> prop.getName().equals("textures"));
            
            // Restore original skin if available
            if (werewolfPlayer.getOriginalSkinValue() != null) {
                String signature = werewolfPlayer.getOriginalSkinSignature();
                String signed = (signature == null || signature.isBlank()) ? null : signature;
                ProfileProperty originalSkin = new ProfileProperty("textures",
                    werewolfPlayer.getOriginalSkinValue(),
                    signed);
                profile.getProperties().add(originalSkin);
            }
            
            // Apply the updated profile
            player.setPlayerProfile(profile);
            refreshPlayerSkin(player);

            plugin.getLogger().info("Restored original skin for player: " + player.getName());
            return true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to restore original skin for player: " + player.getName(), e);
            return false;
        }
    }
    
    /**
     * Gets the werewolf skin property for a given type.
     * Loads from skins.yml (texture values from MineSkin.org).
     *
     * @param skinType The werewolf type (alpha, witherfang, etc.).
     * @return The ProfileProperty for the skin, or null if not found.
     */
    private ProfileProperty getWerewolfSkin(String skinType) {
        return werewolfSkins.get(skinType.toLowerCase());
    }
    
    /**
     * Copies texture values from the bundled skins.yml into an existing file when the
     * server's copy has a blank value. Non-blank values are left alone, so a custom
     * texture is never replaced. A file that cannot be parsed is left unchanged:
     * {@code loadConfiguration} would return an empty config and a later save would
     * replace every custom skin with the bundled defaults.
     *
     * @param skinsFile The server's skins.yml.
     */
    private void fillBlankSkinTextures(File skinsFile) {
        FileConfiguration defaults = ConfigUpdater.loadDefaultConfigFromJar(plugin, "skins.yml");
        if (defaults == null) {
            return;
        }
        ConfigurationSection defaultSkins = defaults.getConfigurationSection("skins");
        if (defaultSkins == null) {
            return;
        }

        FileConfiguration user = new YamlConfiguration();
        try {
            user.load(skinsFile);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE,
                "Could not read skins.yml, so blank textures were not filled. The file was left unchanged.", e);
            return;
        }
        boolean changed = false;
        for (String skinName : defaultSkins.getKeys(false)) {
            ConfigurationSection def = defaultSkins.getConfigurationSection(skinName);
            if (def == null) {
                continue;
            }
            String defaultValue = def.getString("value", "");
            if (defaultValue == null || defaultValue.isBlank()) {
                continue;
            }
            String userValue = user.getString("skins." + skinName + ".value", "");
            if (userValue != null && !userValue.isBlank()) {
                continue;
            }
            user.set("skins." + skinName + ".value", defaultValue);
            String defaultSignature = def.getString("signature", "");
            user.set("skins." + skinName + ".signature", defaultSignature == null ? "" : defaultSignature);
            changed = true;
            plugin.getLogger().info("Filled blank texture for skin '" + skinName + "' from the bundled defaults.");
        }

        if (!changed) {
            return;
        }
        try {
            user.save(skinsFile);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save filled skin textures to skins.yml", e);
        }
    }

    /**
     * Reloads skin textures from skins.yml.
     * Useful after updating skins.yml without restarting the server.
     */
    public void reloadSkins() {
        werewolfSkins.clear();
        loadSkins();
    }
    
    /**
     * Gets the number of loaded werewolf skins.
     *
     * @return The number of loaded skins.
     */
    public int getLoadedSkinCount() {
        return werewolfSkins.size();
    }
    
    /**
     * Forces online viewers to re-fetch the player's profile so a changed skin renders.
     * {@code setPlayerProfile} updates the profile data but does not re-render the skin for
     * clients already tracking the player; hiding then re-showing them triggers a fresh
     * player-info + entity spawn. (A player's own first-person view of their skin only
     * refreshes on respawn/relog.)
     *
     * @param player The player whose skin just changed.
     */
    private void refreshPlayerSkin(Player player) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) {
                viewer.hidePlayer(plugin, player);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (!viewer.equals(player)) {
                    viewer.showPlayer(plugin, player);
                }
            }
        }, 2L);
    }

    /**
     * Applies the resource pack to a player if configured.
     *
     * @param player The player to apply the resource pack to.
     */
    private void applyResourcePack(Player player) {
        String resourcePackUrl = null;
        String hash = null;
        byte[] hashBytes = null;
        
        // Try to use ResourcePackServer if available
        org.clockworx.werewolf.server.ResourcePackServer server = plugin.getResourcePackServer();
        if (server != null && server.isStarted()) {
            String host = plugin.getWerewolfConfig().getResourcePackServerHost();
            resourcePackUrl = server.getResourcePackUrl(host);
            hash = server.getResourcePackHashHex();
            hashBytes = server.getResourcePackHash();
        }
        
        // Fall back to config values if server not available
        if (resourcePackUrl == null || resourcePackUrl.isEmpty()) {
            resourcePackUrl = plugin.getWerewolfConfig().getResourcePackUrl();
        }
        
        if (hash == null || hash.isEmpty()) {
            hash = plugin.getWerewolfConfig().getResourcePackHash();
        }
        
        if (resourcePackUrl != null && !resourcePackUrl.isEmpty()) {
            boolean required = plugin.getWerewolfConfig().isResourcePackRequired();
            
            try {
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

                UUID packId = UUID.nameUUIDFromBytes(resourcePackUrl.getBytes(StandardCharsets.UTF_8));
                ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(packId, URI.create(resourcePackUrl), hashHex);
                player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(info)
                    .required(required)
                    .replace(true)
                    .build());

                if (required) {
                    plugin.getLogger().info("Resource pack applied to " + player.getName() + " (required)");
                } else {
                    plugin.getLogger().info("Resource pack applied to " + player.getName());
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Failed to apply resource pack to player: " + player.getName(), e);
            }
        }
    }

    /**
     * @param bytes Raw digest bytes.
     * @return Lowercase hex.
     */
    private static String toHex(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    /**
     * @param hash Candidate SHA-1 hex digest.
     * @return True when {@code hash} is 40 hexadecimal characters.
     */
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
}

