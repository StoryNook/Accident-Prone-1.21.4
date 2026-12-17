package com.storynook.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Offers the bundled resource pack to players as they join (config {@code Resource_Pack}).
 *
 * <p>Out of the box nothing needs setting up: the pack of a released version is published on the
 * plugin's release page, and at start the server checks once that the published file is the very
 * pack inside this jar. Only then is it offered, so players never get a pack that does not fit.
 * An owner can instead name a web address, or let the plugin hand the zip out on a port of its own
 * (that port serves the one file and nothing else).
 */
public final class PackServer implements Listener {
    private final JavaPlugin plugin;
    private final String zipName;
    private File zip;
    private String sha1;
    private byte[] sha1Bytes;
    /** A fixed address every player gets (the owner's, or the published pack once checked); null = none. */
    private volatile String fixedUrl;
    private String publicHost;
    private String prompt;
    private int port;
    private boolean required;
    private HttpServer http;
    private ExecutorService pool;
    private boolean warnedNoAddress;

    public PackServer(JavaPlugin plugin, String zipName) {
        this.plugin = plugin;
        this.zipName = zipName;
    }

    /** True when packs may be offered (the caller then registers this as a listener). */
    public boolean start() {
        if (!plugin.getConfig().getBoolean("Resource_Pack.Send", true)) return false;
        required = plugin.getConfig().getBoolean("Resource_Pack.Required", false);
        String configured = plugin.getConfig().getString("Resource_Pack.Url", "");
        publicHost = plugin.getConfig().getString("Resource_Pack.Public_Host", "");
        prompt = plugin.getConfig().getString("Resource_Pack.Prompt", "");
        port = plugin.getConfig().getInt("Resource_Pack.Port", 0);
        zip = new File(plugin.getDataFolder(), zipName);
        if (!zip.isFile()) {
            plugin.getLogger().warning("Resource pack not offered: " + zipName + " is missing from the plugin folder.");
            return false;
        }
        try (InputStream in = Files.newInputStream(zip.toPath())) {
            sha1 = PackOffer.sha1Hex(in);
            sha1Bytes = PackOffer.hexToBytes(sha1);
        } catch (Exception e) {
            plugin.getLogger().warning("Resource pack not offered: could not read " + zipName + " (" + e + ")");
            return false;
        }
        if (configured != null && !configured.trim().isEmpty()) {
            fixedUrl = configured.trim();
            return true;
        }
        if (port > 0) startOwnPort();
        String published = PackOffer.releaseUrl(plugin.getDescription().getVersion());
        if (published != null) {
            plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> checkPublished(published));
        }
        return true;
    }

    /** Download the published pack once and use it only when it is exactly the pack in this jar. */
    private void checkPublished(String published) {
        String why;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(published))
                    .timeout(Duration.ofSeconds(60)).GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    why = "no pack is published for this version yet";
                } else if (sha1.equals(PackOffer.sha1Hex(body))) {
                    fixedUrl = published;
                    plugin.getLogger().info("Players are offered the resource pack from " + published);
                    return;
                } else {
                    why = "the published pack is not the one in this jar";
                }
            }
        } catch (Exception e) {
            why = "the release page could not be reached (" + e.getClass().getSimpleName() + ")";
        }
        plugin.getLogger().info("Resource pack: " + why + (http != null
                ? "; handing it out on port " + port + " instead."
                : "; players are not offered it. See Resource_Pack in config.yml."));
    }

    private void startOwnPort() {
        try {
            http = HttpServer.create(new InetSocketAddress(port), 16);
            pool = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "AccidentProne-pack");
                t.setDaemon(true);
                return t;
            });
            http.setExecutor(pool);
            http.createContext("/", this::serve);
            http.start();
        } catch (Exception e) {
            http = null;
            plugin.getLogger().warning("Resource pack: port " + port + " could not be opened (" + e + ")");
        }
    }

    public void stop() {
        if (http != null) http.stop(0);
        if (pool != null) pool.shutdownNow();
        http = null;
        pool = null;
    }

    /** Only the pack itself is ever served; every other request gets "not found". */
    private void serve(HttpExchange exchange) {
        try {
            boolean wanted = "GET".equals(exchange.getRequestMethod())
                    && ("/" + PackOffer.fileName(sha1)).equals(exchange.getRequestURI().getPath());
            if (!wanted || !zip.isFile()) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.sendResponseHeaders(200, zip.length());
            try (OutputStream out = exchange.getResponseBody()) {
                Files.copy(zip.toPath(), out);
            }
        } catch (Exception ignored) {
            // the player closed the connection: nothing to do
        } finally {
            exchange.close();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            String address = fixedUrl;
            if (address == null && http != null) {
                address = PackOffer.url("", publicHost, connectedTo(player), port, sha1);
                if (address == null && !warnedNoAddress) {
                    warnedNoAddress = true;
                    plugin.getLogger().warning("Resource pack not offered: set Resource_Pack.Public_Host in config.yml to the address players use.");
                }
            }
            if (address == null) return;
            try {
                player.setResourcePack(address, sha1Bytes, prompt == null || prompt.isEmpty() ? null : prompt, required);
            } catch (Throwable t) {
                plugin.getLogger().warning("Resource pack not offered to " + player.getName() + ": " + t);
            }
        }, 20L);
    }

    /** The address this player typed to connect (Paper only; null elsewhere). */
    private static String connectedTo(Player player) {
        try {
            Object host = player.getClass().getMethod("getVirtualHost").invoke(player);
            return host instanceof InetSocketAddress a ? a.getHostString() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
