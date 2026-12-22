/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.services.FriendsService;
import com.mojang.authlib.services.MinecraftServicesDiscoveryService;
import com.mojang.authlib.services.ProfileResult;
import com.mojang.authlib.services.signaling.MinecraftServicesSignalingService;
import com.mojang.realmsclient.RealmsAvailability;
import com.mojang.realmsclient.client.RealmsClient;
import com.mojang.realmsclient.gui.RealmsDataFetcher;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import net.minecraft.client.gui.screens.social.RemoteFriendListUpdateHandler;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.client.resources.server.DownloadedPackSource;
import net.minecraft.client.telemetry.ClientTelemetryManager;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class AltSessions {
    private static Prepared launcher;
    private static volatile User managedUser;

    private AltSessions() {
    }

    public static boolean isManaged(User user) {
        return user != null && user == managedUser;
    }

    public static User original() {
        return launcher == null ? Minecraft.getInstance().getUser() : launcher.user;
    }

    public static void restore() {
        if (launcher == null) return;
        launcher.install(disconnectedClient());
        managedUser = null;
        launcher = null;
    }

    private static Minecraft disconnectedClient() {
        final Minecraft client = Minecraft.getInstance();
        if (!client.isSameThread() || client.level != null || client.getConnection() != null
                || client.hasSingleplayerServer() || client.pendingConnection != null
                || client.gui.screen() instanceof ConnectScreen) {
            throw new IllegalStateException("Return to the title screen before switching accounts.");
        }
        return client;
    }

    // Both title buttons and the social manager read these futures synchronously.
    public static Prepared prepare(String name, UUID id, String accessToken) throws IOException {
        final Minecraft client = Minecraft.getInstance();
        final User user = new User(name, id, accessToken, Optional.empty(), Optional.empty());
        final UserApiService api = Prepared.SERVICES.createUserApiService(accessToken);
        final UserApiService.UserProperties permissions;
        try {
            permissions = api.fetchProperties();
        } catch (AuthenticationException exception) {
            throw new IOException("Could not load Minecraft account permissions.");
        }

        ProfileResult profile = client.services().sessionService().fetchProfile(id, true);
        if (profile != null && !name.equals(profile.profile().name())) {
            // The profile endpoint can lag behind a successful name change.
            profile = new ProfileResult(new GameProfile(id, name, profile.profile().properties()), profile.actions());
        }
        final ProfileKeyPairManager keys = ProfileKeyPairManager.create(api, user, client.gameDirectory.toPath());
        return new Prepared(user, api, CompletableFuture.completedFuture(permissions),
                CompletableFuture.completedFuture(profile), keys, ReportingContext.create(ReportEnvironment.local(), api));
    }

    public record Prepared(User user, UserApiService api, CompletableFuture<UserApiService.UserProperties> permissions,
                           CompletableFuture<ProfileResult> profile, ProfileKeyPairManager keys, ReportingContext reports) {
        private static final MinecraftServicesDiscoveryService SERVICES = MinecraftServicesDiscoveryService.create(
                Minecraft.getInstance().getProxy(), !Minecraft.getInstance().isOfflineDeveloperMode(),
                SharedConstants.getCurrentVersion().id());

        @Override
        public String toString() {
            return "Prepared[redacted]";
        }

        public void apply() {
            final Minecraft client = disconnectedClient();
            if (launcher == null) {
                launcher = new Prepared(client.getUser(), client.userApiService, client.userPropertiesFuture,
                        client.profileFuture, client.getProfileKeyPairManager(), client.getReportingContext());
            }
            install(client);
            managedUser = user;
        }

        private void install(Minecraft client) {
            final FriendsService friends = SERVICES.createFriendsService(user.getAccessToken());
            final MinecraftServicesSignalingService signaling = client.isOfflineDeveloperMode()
                    ? null : SERVICES.createSignalingService(user.getAccessToken());
            client.playerSocialManager.getPresenceHandler().sendOfflinePresence();
            if (client.signalingClient != null) {
                client.signalingClient.close();
            }
            client.remoteFriendListUpdateHandler.close();
            client.telemetryManager.close();

            client.user = user;
            client.userApiService = api;
            client.userPropertiesFuture = permissions;
            client.profileFuture = profile;
            client.profileKeyPairManager = keys;
            client.reportingContext = reports;
            client.telemetryManager = new ClientTelemetryManager(client, api, user);

            // The pack downloader captures the player's name and UUID for its request headers.
            final DownloadedPackSource packs = client.getDownloadedPackSource();
            packs.manager.downloader = packs.createDownloader(packs.downloadQueue, client, user, client.getProxy());
            RealmsClient.realmsClientInstance = null;
            RealmsAvailability.future = null;
            client.realmsDataFetcher = new RealmsDataFetcher(RealmsClient.getOrCreate(client));

            final RemoteFriendListUpdateHandler updates = new RemoteFriendListUpdateHandler(friends, client);
            client.remoteFriendListUpdateHandler = updates;
            client.playerSocialManager = new PlayerSocialManager(client, api, friends, updates);
            if (client.playerSocialManager.isFriendListEnabled()) {
                updates.start();
            }
            client.signalingClient = signaling;
            if (signaling != null) {
                signaling.addPresenceListener(client.playerSocialManager.getPresenceHandler()::updatePresenceWith);
                signaling.addFriendsListener(update -> updates.applyFriendUpdate(update.updateType(), update.friendDto()));
                signaling.start();
            }
        }
    }
}
