/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.proxy;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.nio.NioSocketChannel;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyRouteTest {
    @Test
    void minecraftWaitsForTheGatewayToAcceptTheTunnel() throws Exception {
        final EventLoopGroup group = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        try (final ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(3000);
            final SavedProxy proxy = new SavedProxy("Local", "127.0.0.1:" + server.getLocalPort(),
                    "", "", SavedProxy.Type.HTTP, null);
            final ProxyRoute route = new ProxyRoute(proxy);
            for (final boolean accept : new boolean[]{true, false}) {
                final ChannelFuture connection = new Bootstrap().group(group).channel(NioSocketChannel.class)
                        .handler(route.wrap(new ChannelInboundHandlerAdapter() {
                            @Override
                            public void exceptionCaught(ChannelHandlerContext context, Throwable cause) {
                                context.close();
                            }
                        })).connect(new InetSocketAddress("127.0.0.1", 25565));
                try (final Socket gateway = server.accept()) {
                    gateway.setSoTimeout(3000);
                    final BufferedReader reader = new BufferedReader(new InputStreamReader(
                            gateway.getInputStream(), StandardCharsets.US_ASCII));
                    assertEquals("CONNECT 127.0.0.1:25565 HTTP/1.1", reader.readLine());
                    assertFalse(connection.isDone());
                    final String status = accept ? "200 Connection established" : "407 Proxy Authentication Required";
                    gateway.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    assertTrue(connection.await(3000));
                    assertEquals(accept, connection.isSuccess());
                } finally {
                    connection.channel().close();
                }
            }
        } finally {
            group.shutdownGracefully(0, 1, TimeUnit.SECONDS).sync();
        }
    }
}
