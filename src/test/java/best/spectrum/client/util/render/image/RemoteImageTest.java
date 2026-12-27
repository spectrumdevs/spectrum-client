/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteImageTest {
    @Test
    void zeroPrefixDoesNotMatchPublicAddresses() throws Exception {
        final InetSocketAddress publicIpv4 = new InetSocketAddress(InetAddress.getByName("1.1.1.1"), 443);
        final InetSocketAddress publicIpv6 = new InetSocketAddress(InetAddress.getByName("2606:4700:4700::1111"), 443);
        final InetAddress localIpv4 = InetAddress.getByName("10.0.0.2");
        final InetAddress localIpv6 = InetAddress.getByName("fe80::1");

        assertFalse(RemoteImage.onSubnet(publicIpv4, localIpv4, 0));
        assertFalse(RemoteImage.onSubnet(publicIpv6, localIpv6, 0));
        assertTrue(RemoteImage.onSubnet(new InetSocketAddress(localIpv4, 443), localIpv4, 0));
    }

    @Test
    void validPrefixMatchesSameSubnetOnly() throws Exception {
        final InetAddress local = InetAddress.getByName("198.51.100.10");

        assertTrue(RemoteImage.onSubnet(new InetSocketAddress(InetAddress.getByName("198.51.100.42"), 443), local, 24));
        assertFalse(RemoteImage.onSubnet(new InetSocketAddress(InetAddress.getByName("1.1.1.1"), 443), local, 24));
        assertFalse(RemoteImage.onSubnet(new InetSocketAddress(InetAddress.getByName("198.51.100.42"), 443), local, 33));
        assertFalse(RemoteImage.onSubnet(new InetSocketAddress(InetAddress.getByName("198.51.100.42"), 443), local, -1));
    }
}
