/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.proxy;

import com.google.common.net.InetAddresses;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOption;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import net.minecraft.server.network.EventLoopGroupHolder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class ProxyProbe {
    private static final String HOST = "api.ipify.org";
    private static final int TIMEOUT = 5000;

    private ProxyProbe() {
    }

    static List<SavedProxy.Type> candidates(SavedProxy proxy) {
        final List<SavedProxy.Type> types = new ArrayList<>();
        types.add(SavedProxy.Type.SOCKS5);
        if (!proxy.username().contains(":")) {
            types.add(SavedProxy.Type.HTTP);
        }
        if (proxy.password().isEmpty()) {
            types.add(SavedProxy.Type.SOCKS4);
        }
        return types;
    }

    public static ProxyRoute detect(SavedProxy proxy) throws IOException {
        for (final SavedProxy.Type type : candidates(proxy)) {
            final ProxyRoute route = new ProxyRoute(proxy.withType(type));
            try {
                connect(route).close();
                return route;
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                throw new IOException("Proxy test cancelled.");
            } catch (IOException failed) {
                // A failed handshake can mean the gateway speaks another protocol.
            }
        }
        throw new IllegalArgumentException("Check your login or select the protocol manually.");
    }

    private static Channel connect(ProxyRoute route) throws IOException, InterruptedException {
        final EventLoopGroupHolder group = EventLoopGroupHolder.remote(false);
        final ChannelFuture connection = new Bootstrap().group(group.eventLoopGroup()).channel(group.channelCls())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, TIMEOUT).disableResolver()
                .handler(route.wrap(new ChannelInboundHandlerAdapter() {
                    @Override
                    public void exceptionCaught(ChannelHandlerContext context, Throwable cause) {
                        // Protocol mismatches are expected during detection.
                        context.close();
                    }
                })).connect(InetSocketAddress.createUnresolved(HOST, 443));
        try {
            if (!connection.await(TIMEOUT) || !connection.isSuccess()) {
                throw new IOException("Proxy connection failed.");
            }
            return connection.channel();
        } catch (IOException | InterruptedException failure) {
            connection.channel().close();
            throw failure;
        }
    }

    public static String checkIp(ProxyRoute route) throws Exception {
        final SslContext ssl = SslContextBuilder.forClient().endpointIdentificationAlgorithm("HTTPS").build();
        final CompletableFuture<String> result = new CompletableFuture<>();
        final Channel channel = connect(route);
        try {
            channel.closeFuture().addListener(ignored ->
                    result.completeExceptionally(new IOException("Proxy closed the connection.")));
            channel.pipeline().addLast(ssl.newHandler(channel.alloc(), HOST, 443), new HttpClientCodec(),
                    new HttpObjectAggregator(512), new SimpleChannelInboundHandler<FullHttpResponse>() {
                        @Override
                        protected void channelRead0(ChannelHandlerContext context, FullHttpResponse response) {
                            final String ip = response.content().toString(StandardCharsets.US_ASCII).trim();
                            if (response.status().equals(HttpResponseStatus.OK) && InetAddresses.isInetAddress(ip)) {
                                result.complete(ip);
                            } else {
                                result.completeExceptionally(new IOException("Invalid IP response."));
                            }
                        }

                        @Override
                        public void exceptionCaught(ChannelHandlerContext context, Throwable cause) {
                            result.completeExceptionally(cause);
                        }
                    });
            final DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
            request.headers().set(HttpHeaderNames.HOST, HOST);
            channel.writeAndFlush(request);
            return result.get(TIMEOUT, TimeUnit.MILLISECONDS);
        } finally {
            channel.close();
        }
    }
}
