package com.storynook.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Offers the bundled resource pack to players as they join (config {@code Resource_Pack}). Unless
 * the owner names a web address, the plugin hands the zip out itself on a small web port that
 * serves that one file and nothing else.
 */
public final class PackServer implements Listener {
    private final JavaPlugin plugin;
    private final String zipName;
    private File zip;
    private String sha1;
    private byte[] sha1Bytes;
    private String url;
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

    /** True when packs will be offered (the caller then registers this as a listener). */
    public boolean start() {
        if (!plugin.getConfig().getBoolean("Resource_Pack.Send", false)) return false;
        required = plugin.getConfig().getBoolean("Resource_Pack.Required", false);
        url = plugin.getConfig().getString("Resource_Pack.Url", "");
        publicHost = plugin.getConfig().getString("Resource_Pack.Public_Host", "");
        prompt = plugin.getConfig().getString("Resource_Pack.Prompt", "");
        port = plugin.getConfig().getInt("Resource_Pack.Port", 8163);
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
        if (url == null || url.trim().isEmpty()) {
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
                plugin.getLogger().info("Handing out the resource pack on port " + port + " (" + PackOffer.fileName(sha1) + ").");
            } catch (Exception e) {
                http = null;
                plugin.getLogger().warning("Resource pack not offered: port " + port + " could not be opened (" + e + ")");
                return false;
            }
        }
        return true;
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
            String address = PackOffer.url(url, publicHost, connectedTo(player), port, sha1);
            if (address == null) {
                if (!warnedNoAddress) {
                    warnedNoAddress = true;
                    plugin.getLogger().warning("Resource pack not offered: set Resource_Pack.Public_Host in config.yml to the address players use.");
                }
                return;
            }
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
