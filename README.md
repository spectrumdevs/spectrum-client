# Spectrum Client [WIP]

Free, source-available Minecraft utility mod by Spectrum Development.

### Spectrum Client is incomplete as of right now.

# Version
- Spectrum is currently built against Minecraft Java Edition 26.4.1.

# Accounts

Open **Accounts** on the title screen to switch profiles. **Restore** switches back to the launcher session.

**Record Hypixel Bans** is off by default. When enabled, a Hypixel ban notice updates the matching saved profile, including a profile signed in through the launcher. Each countdown uses the unban time saved by profile UUID in `config/spectrum/altmanager/hypixel-bans.json`.

The manager saves tokens in plain text in `config/spectrum/altmanager/accounts.json`. Keep that file and the `imports` folder private. Import only files for accounts you own. Deleting a saved account leaves the original import files in place.

### Microsoft sign-in

Choose **Accounts → Add Account... → Sign in with Microsoft** to open your default browser. Spectrum uses authorization code flow with PKCE and a temporary loopback listener. Minecraft sign-in requires Mojang to approve the app's client ID.

#### Using your own app registration in a fork

1. [Register a desktop app in Microsoft Entra](https://learn.microsoft.com/en-us/entra/identity-platform/scenario-desktop-app-registration) that supports personal Microsoft accounts. Add `http://localhost` under **Mobile and desktop applications**.
2. [Request Minecraft Java Edition API access](https://aka.ms/mce-reviewappid) for the application ID.
3. Replace `microsoft_client_id` in `gradle.properties` with your public application ID or pass `-Pmicrosoft_client_id=<application-id>` to Gradle. Never put a client secret in the mod.

Pass `-Pmicrosoft_client_id=` to disable browser sign-in. Manual tokens and file imports still work.

# Multiplayer proxies

Open **Multiplayer → Proxy → Add** and enter a `host:port`, plus credentials if required. Save the profile and select **Use Proxy**. Auto detects SOCKS5, HTTP CONNECT or SOCKS4 by testing a tunnel to `api.ipify.org:443`. Choose the protocol yourself to skip detection. **Check IP** queries that service through the active proxy.

Server pings and joins reuse the saved session, including after a restart. **Refresh IP** requests a new session for future connections. **Disable** returns to direct connections. Neither changes a game already in progress.

- IPRoyal residential gateways automatically use a [sticky session](https://docs.iproyal.com/proxies/residential/proxy/rotation) for up to seven days. The provider can replace an unavailable exit sooner.
- For another sticky provider, replace the session ID in its username or password with `{session}`, for example `customer-session-{session}`. Spectrum supplies an eight-character ID. A provider that rotates every connection without a session option cannot be pinned by the client.
- For a regular proxy, leave credentials as supplied. Keep `config/spectrum/proxies.json` private. It stores passwords in plain text.

The local `.proxy` command supports `list`, `current`, `add`, `use`, `remove`, `disable` and `refresh`. Use the GUI for masked password entry.

# Credits

- [FabricMC](https://fabricmc.net/) - For their amazing mod loader and Fabric API

# License

Spectrum Client is licensed under [Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International](LICENSE).
Noncommercial redistribution and renamed forks are allowed. Shared forks must
credit Spectrum Development, identify their changes, and follow the ShareAlike
terms. Commercial redistribution requires separate permission.
