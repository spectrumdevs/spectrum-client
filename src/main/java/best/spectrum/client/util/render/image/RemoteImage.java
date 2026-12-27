/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import best.spectrum.client.SpectrumClient;
import com.google.common.net.InetAddresses;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.ipfilter.IpFilterRuleType;
import io.netty.handler.ipfilter.IpSubnetFilterRule;
import io.netty.handler.ssl.SslHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.server.network.EventLoopGroupHolder;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

final class RemoteImage {
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;
    private static final int RESPONSE_TIMEOUT_SECONDS = 15;
    private static final IpSubnetFilterRule GLOBAL_IPV6 = new IpSubnetFilterRule("2000::/3", IpFilterRuleType.ACCEPT);
    private static final List<IpSubnetFilterRule> SPECIAL_USE = Stream.of(
            "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
            "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16",
            "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
            "2001::/23", "2001:db8::/32", "2002::/16", "3ffe::/16", "3fff::/20")
            .map(cidr -> new IpSubnetFilterRule(cidr, IpFilterRuleType.REJECT))
            .toList();

    private RemoteImage() {
    }

    static byte[] read(URI uri) throws IOException {
        final ProxySelector selector = ProxySelector.getDefault();
        if (Minecraft.getInstance().getProxy().type() != Proxy.Type.DIRECT
                || (selector != null && selector.select(uri).stream().anyMatch(proxy -> proxy.type() != Proxy.Type.DIRECT))) {
            throw new IOException("Image downloads require a direct connection");
        }

        final boolean secure = uri.getScheme().equalsIgnoreCase("https");
        final String host = uri.getHost();
        final int port = secure ? 443 : 80;
        final InetSocketAddress peer = resolve(host, port);
        return download(uri, peer, secure);
    }

    private static InetSocketAddress resolve(String host, int port) throws IOException {
        final String name = host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
        final InetAddress[] addresses;
        if (InetAddresses.isInetAddress(name)) {
            addresses = new InetAddress[] {InetAddresses.forString(name)};
        } else {
            final String domain = name.toLowerCase(Locale.ROOT);
            if (!domain.contains(".") || domain.endsWith(".") || domain.endsWith(".local")
                    || domain.endsWith(".localhost") || domain.endsWith(".internal") || domain.endsWith(".home.arpa")) {
                throw new IOException("Image URL must use a public Internet host");
            }
            // An absolute name avoids searching local DNS suffixes.
            addresses = lookup(name + ".");
        }
        for (final InetAddress address : addresses) {
            if (!isPublicAddress(new InetSocketAddress(address, port))) {
                throw new IOException("Image URL must use a public Internet address");
            }
        }
        // Connect to the checked address itself. TLS and the Host header still use the original name.
        return new InetSocketAddress(addresses[0], port);
    }

    private static InetAddress[] lookup(String name) throws IOException {
        final Future<InetAddress[]> task;
        try {
            task = DnsExecutor.INSTANCE.submit(() -> InetAddress.getAllByName(name));
        } catch (RejectedExecutionException busy) {
            throw new IOException("Previous image DNS lookup is still running");
        }
        try {
            return task.get(CONNECT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            throw new IOException("Image host lookup timed out");
        } catch (ExecutionException failed) {
            throw new IOException("Could not resolve the image host");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Image load cancelled");
        } finally {
            task.cancel(true);
        }
    }

    static boolean isPublicAddress(InetSocketAddress peer) throws SocketException {
        final InetAddress address = peer.getAddress();
        if (address instanceof Inet6Address && !GLOBAL_IPV6.matches(peer)) return false;
        if (SPECIAL_USE.stream().anyMatch(rule -> rule.matches(peer))) return false;

        // A LAN can use public address space, particularly an ISP-delegated IPv6 prefix.
        return NetworkInterface.networkInterfaces().flatMap(network -> network.getInterfaceAddresses().stream())
                .noneMatch(local -> onSubnet(peer, local));
    }

    private static boolean onSubnet(InetSocketAddress peer, InterfaceAddress local) {
        return onSubnet(peer, local.getAddress(), local.getNetworkPrefixLength());
    }

    static boolean onSubnet(InetSocketAddress peer, InetAddress address, int prefix) {
        if (address.equals(peer.getAddress())) return true;
        if (prefix <= 0 || prefix > address.getAddress().length * Byte.SIZE) return false;
        return new IpSubnetFilterRule(address, prefix, IpFilterRuleType.REJECT).matches(peer);
    }

    private static byte[] download(URI uri, InetSocketAddress peer, boolean secure) throws IOException {
        final EventLoopGroupHolder transport = EventLoopGroupHolder.remote(false);
        final CompletableFuture<byte[]> result = new CompletableFuture<>();
        final ChannelFuture connect = new Bootstrap()
                .group(transport.eventLoopGroup())
                .channel(transport.channelCls())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, CONNECT_TIMEOUT_MILLIS)
                .handler(new ChannelInitializer<>() {
                    @Override
                    protected void initChannel(Channel channel) throws Exception {
                        if (secure) {
                            // Remote image hosts must never receive a client certificate from the player's JVM.
                            final SSLContext ssl = SSLContext.getInstance("TLS");
                            ssl.init(new KeyManager[0], null, null);
                            final SSLEngine tls = ssl.createSSLEngine(uri.getHost(), peer.getPort());
                            tls.setUseClientMode(true);
                            final SSLParameters parameters = tls.getSSLParameters();
                            parameters.setEndpointIdentificationAlgorithm("HTTPS");
                            tls.setSSLParameters(parameters);
                            channel.pipeline().addLast(new SslHandler(tls));
                        }
                        channel.pipeline().addLast(new HttpClientCodec(), new HttpObjectAggregator(ImageData.MAX_BYTES),
                                new ResponseHandler(result));
                    }
                }).connect(peer);
        final Channel channel = connect.channel();
        try {
            if (!connect.await(CONNECT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS) || !connect.isSuccess()) {
                throw new IOException("Could not connect to image host");
            }

            final String path = uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            final String target = uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
            final DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, target);
            request.headers().set(HttpHeaderNames.HOST, uri.getRawAuthority());
            request.headers().set(HttpHeaderNames.USER_AGENT, SpectrumClient.CAPITALIZED_MOD_ID + "-ImageESP/1.0");
            request.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            channel.writeAndFlush(request);
            return result.get(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Image load cancelled");
        } catch (TimeoutException timeout) {
            throw new IOException("Image download timed out");
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof IOException failure) {
                throw failure;
            }
            throw new IOException("Image download failed", failed.getCause());
        } finally {
            channel.close();
        }
    }

    private static final class DnsExecutor {
        // Platform DNS lookups can outlive an interrupt. Keep at most one outstanding without tying up the image loader.
        private static final ThreadPoolExecutor INSTANCE = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
                new SynchronousQueue<>(),
                Thread.ofPlatform().daemon().name(SpectrumClient.CAPITALIZED_MOD_ID + " image DNS").factory());
    }

    private static final class ResponseHandler extends SimpleChannelInboundHandler<FullHttpResponse> {
        private final CompletableFuture<byte[]> result;

        private ResponseHandler(CompletableFuture<byte[]> result) {
            this.result = result;
        }

        @Override
        protected void channelRead0(ChannelHandlerContext context, FullHttpResponse response) {
            if (!response.decoderResult().isSuccess()) {
                result.completeExceptionally(new IOException("Invalid HTTP response"));
            } else if (response.status().code() != 200) {
                result.completeExceptionally(new IOException("Image URL returned HTTP " + response.status().code()
                        + ". Use a direct image URL."));
            } else {
                final byte[] bytes = new byte[response.content().readableBytes()];
                response.content().readBytes(bytes);
                result.complete(bytes);
            }
            context.close();
        }

        @Override
        public void channelInactive(ChannelHandlerContext context) {
            result.completeExceptionally(new IOException("Image host closed the connection"));
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext context, Throwable cause) {
            result.completeExceptionally(new IOException("Invalid or oversized image response"));
            context.close();
        }
    }
}
