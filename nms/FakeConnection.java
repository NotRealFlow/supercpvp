package com.ultimatecpvp.nms;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

public class FakeConnection extends Connection {
    private final SocketAddress fakeAddress = new InetSocketAddress("127.0.0.1", 25565);

    public FakeConnection() {
        super(PacketFlow.SERVERBOUND);
        EmbeddedChannel embedded = new EmbeddedChannel();
        try {
            for (Field f : Connection.class.getDeclaredFields()) {
                if (Channel.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    f.set(this, embedded);
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean isConnected() {
        return true;
    }

    @Override
    public SocketAddress getRemoteAddress() {
        return fakeAddress;
    }

    @Override
    public void send(Packet<?> packet) {
        // Drop outgoing packets to fake player
    }

    @Override
    public void send(Packet<?> packet, ChannelFutureListener listener) {
        // Drop outgoing packets cleanly without violating Netty Future non-null contracts
    }

    @Override
    public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        send(packet, listener);
    }

    @Override
    public void flushChannel() {}

    @Override
    public void disconnect(Component message) {}
}
