package com.ohacd.matchbox.game.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ohacd.matchbox.Matchbox;
import org.bukkit.Bukkit;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Sends a get request to modrinth API to check the project latest version
 */
public class CheckProjectVersion {
    private static final int TIMEOUT_MILLIS = 5000;
    private final Matchbox plugin;

    /**
     * Creates the version checker for the plugin.
     *
     * @param plugin plugin instance used for scheduling and logging
     */
    public CheckProjectVersion(Matchbox plugin) {
        this.plugin = plugin;
    }

    /**
     * Asynchronously checks the latest project version from the remote API and invokes the callback.
     * The callback receives {@code null} if the version could not be fetched.
     *
     * @param callback consumer receiving the latest version string, or null on failure
     */
    public void checkLatestVersion(Consumer<String> callback) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String latestVersion = null;
            try {
                HttpURLConnection connection = (HttpURLConnection) URI
                    .create("https://api.modrinth.com/v2/project/umketzP5/version")
                    .toURL()
                    .openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(TIMEOUT_MILLIS);
                connection.setReadTimeout(TIMEOUT_MILLIS);

                StringBuilder response = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                }

                JsonArray array = JsonParser.parseString(response.toString()).getAsJsonArray();
                JsonObject latest = array.get(0).getAsJsonObject();
                latestVersion = latest.get("version_number").getAsString();
            } catch (Exception e) {
                plugin.getLogger().warning("Could not check for Matchbox updates: " + e.getMessage());
            }
            callback.accept(latestVersion);
        });
    }

    /**
     * Returns true only when a newer version than {@code current} was successfully fetched.
     *
     * @param current the running plugin version
     * @param latest the latest published version, or null if it could not be fetched
     * @return true if players should be told about an update
     */
    public static boolean isUpdateAvailable(String current, String latest) {
        return latest != null && !isUpToDate(current, latest);
    }

    /**
     * Returns true when {@code current} is the same as or newer than {@code latest}.
     * Versions are compared numerically part by part ("0.9.10" > "0.9.9", "0.9.7.1" > "0.9.7"),
     * ignoring a leading "v". Falls back to a case-insensitive equality check if either
     * version contains no numbers.
     *
     * @param current the running plugin version
     * @param latest the latest published version
     * @return true if no update is needed
     */
    public static boolean isUpToDate(String current, String latest) {
        int[] currentParts = numericParts(current);
        int[] latestParts = numericParts(latest);
        if (currentParts.length == 0 || latestParts.length == 0) {
            return current.equalsIgnoreCase(latest);
        }
        int length = Math.max(currentParts.length, latestParts.length);
        for (int i = 0; i < length; i++) {
            int c = i < currentParts.length ? currentParts[i] : 0;
            int l = i < latestParts.length ? latestParts[i] : 0;
            if (c != l) {
                return c > l;
            }
        }
        return true;
    }

    private static int[] numericParts(String version) {
        String trimmed = version.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1);
        }
        int end = 0;
        while (end < trimmed.length() && (Character.isDigit(trimmed.charAt(end)) || trimmed.charAt(end) == '.')) {
            end++;
        }
        return Arrays.stream(trimmed.substring(0, end).split("\\."))
            .filter(part -> !part.isEmpty())
            .mapToInt(part -> {
                try {
                    return Integer.parseInt(part);
                } catch (NumberFormatException e) {
                    return Integer.MAX_VALUE;
                }
            })
            .toArray();
    }
}
