/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.proxy;

import com.google.common.net.HostAndPort;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.handler.proxy.HttpProxyHandler;
import io.netty.handler.proxy.ProxyHandler;
import io.netty.handler.proxy.Socks4ProxyHandler;
import io.netty.handler.proxy.Socks5ProxyHandler;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

public final class ProxyRoute {
    private final SavedProxy proxy;
    private InetSocketAddress gateway;

    public ProxyRoute(SavedProxy proxy) {
        this.proxy = proxy;
    }

    public SavedProxy proxy() {
        return proxy;
    }

    private synchronized InetSocketAddress gateway() {
        if (gateway == null || gateway.isUnresolved()) {
            final HostAndPort endpoint = proxy.endpoint();
            gateway = new InetSocketAddress(endpoint.getHost(), endpoint.getPort());
        }
        return gateway;
    }

    public ProxyHandler handler() {
        final InetSocketAddress address = gateway();
        final String username = proxy.loginUsername();
        final String password = proxy.loginPassword();
        return switch (proxy.lastKnownType()) {
            case SOCKS5 -> new Socks5ProxyHandler(address, username, password);
            case SOCKS4 -> new Socks4ProxyHandler(address, username);
            case HTTP -> username.isEmpty() ? new HttpProxyHandler(address)
                    : new HttpProxyHandler(address, username, password);
            case AUTO -> throw new IllegalStateException("Select a proxy protocol first.");
        };
    }

    public ChannelHandler wrap(ChannelHandler vanilla) {
        // Resolve once on the connector thread, then give each channel its own handshake.
        final ProxyHandler tunnel = handler();
        return new ChannelInitializer<>() {
            @Override
            protected void initChannel(Channel channel) {
                channel.pipeline().addLast(vanilla);
                channel.pipeline().addFirst(tunnel, awaitHandshake(tunnel));
            }
        };
    }

    // The server pinger drops a connection if it wakes before Minecraft's channelActive.
    private static ChannelHandler awaitHandshake(ProxyHandler tunnel) {
        return new ChannelOutboundHandlerAdapter() {
            @Override
            public void connect(ChannelHandlerContext context, SocketAddress remote, SocketAddress local,
                                ChannelPromise ready) {
                context.connect(remote, local).addListener(tcp -> {
                    if (!tcp.isSuccess()) {
                        ready.tryFailure(tcp.cause());
                    }
                });
                tunnel.connectFuture().addListener(handshake -> {
                    if (handshake.isSuccess()) {
                        ready.trySuccess();
                    } else {
                        ready.tryFailure(handshake.cause());
                    }
                });
                context.pipeline().remove(this);
            }
        };
    }
}
