package com.storynook.hypermess;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Logger;

import org.bukkit.entity.Player;

/**
 * Tells game clients that some entities ride a player, without the server knowing about it.
 * Real passengers make Bukkit refuse to teleport the player; this way the pieces look glued to
 * the player (the client moves them, perfectly smooth) while teleports keep working.
 *
 * There is no Bukkit API for this, so the "set passengers" packet is built through reflection on
 * the server's own classes (Paper 1.20.5 and newer use the same names). If anything is missing,
 * {@link #available()} is false and callers fall back to moving the pieces themselves.
 */
final class FakeMount {
    private FakeMount() {}

    private static final Logger LOG = Logger.getLogger("AccidentProne-Hypermess");
    private static Object codec;          // ClientboundSetPassengersPacket.STREAM_CODEC
    private static Method decode;         // StreamDecoder.decode(buffer)
    private static Method wrap;           // Unpooled.wrappedBuffer(byte[])
    private static java.lang.reflect.Constructor<?> friendlyBuf;
    private static Method getHandle;      // CraftPlayer.getHandle()
    private static Field connection;      // ServerPlayer.connection
    private static Method send;           // connection.send(Packet)
    private static boolean ok;
    private static boolean failedOnce;

    static {
        try {
            Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundSetPassengersPacket");
            Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");
            Class<?> byteBuf = Class.forName("io.netty.buffer.ByteBuf");
            codec = packet.getField("STREAM_CODEC").get(null);
            decode = Class.forName("net.minecraft.network.codec.StreamDecoder").getMethod("decode", Object.class);
            wrap = Class.forName("io.netty.buffer.Unpooled").getMethod("wrappedBuffer", byte[].class);
            friendlyBuf = Class.forName("net.minecraft.network.FriendlyByteBuf").getConstructor(byteBuf);
            Class<?> serverPlayer = Class.forName("net.minecraft.server.level.ServerPlayer");
            connection = serverPlayer.getField("connection");
            send = connection.getType().getMethod("send", packetType);
            ok = true;
        } catch (Throwable t) {
            ok = false;
            LOG.info("[Hypermess] glued bulge not available on this server (" + t + "); it will follow instead.");
        }
    }

    static boolean available() {
        return ok;
    }

    /** Bytes of the packet body: vehicle id, then the list of passenger ids (all "varint" numbers). */
    static byte[] body(int vehicleId, int[] passengerIds) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varInt(out, vehicleId);
        varInt(out, passengerIds.length);
        for (int id : passengerIds) varInt(out, id);
        return out.toByteArray();
    }

    static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    /** Sends "these entities ride that player" to one viewer. Returns false when it could not be sent. */
    static boolean send(Player viewer, int vehicleId, int[] passengerIds) {
        if (!ok) return false;
        try {
            Object buf = friendlyBuf.newInstance(wrap.invoke(null, (Object) body(vehicleId, passengerIds)));
            Object packet = decode.invoke(codec, buf);
            if (getHandle == null) getHandle = viewer.getClass().getMethod("getHandle");
            Object conn = connection.get(getHandle.invoke(viewer));
            if (conn == null) return false;
            send.invoke(conn, packet);
            return true;
        } catch (Throwable t) {
            if (!failedOnce) {
                failedOnce = true;
                LOG.warning("[Hypermess] could not send the glued-bulge packet: " + t);
            }
            return false;
        }
    }
}
