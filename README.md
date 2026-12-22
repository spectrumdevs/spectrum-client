# Spectrum Client [WIP]

Free, source-available Minecraft utility mod by Spectrum Development.

### Spectrum Client is incomplete as of right now.

# Version
- Spectrum is currently built against Minecraft Java Edition 26.4.1.

# Accounts

Open **Accounts** on the title screen to switch profiles. **Restore** switches back to the launcher session. **Record Hypixel Bans** is off by default.

The manager saves tokens in plain text in `config/spectrum/altmanager/accounts.json`. Keep that file and the `imports` folder private. Import only files for accounts you own. Deleting a saved account leaves the original import files in place.

### Microsoft sign-in

Choose **Accounts → Add Account... → Sign in with Microsoft** to open your default browser. Spectrum uses authorization code flow with PKCE and a temporary loopback listener. Minecraft sign-in requires Mojang to approve the app's client ID.

#### Using your own app registration in a fork

1. [Register a desktop app in Microsoft Entra](https://learn.microsoft.com/en-us/entra/identity-platform/scenario-desktop-app-registration) that supports personal Microsoft accounts. Add `http://localhost` under **Mobile and desktop applications**.
2. [Request Minecraft Java Edition API access](https://aka.ms/mce-reviewappid) for the application ID.
3. Replace `microsoft_client_id` in `gradle.properties` with your public application ID or pass `-Pmicrosoft_client_id=<application-id>` to Gradle. Never put a client secret in the mod.

Pass `-Pmicrosoft_client_id=` to disable browser sign-in. Manual tokens and file imports still work.

# Credits

- [FabricMC](https://fabricmc.net/) - For their amazing mod loader and Fabric API

# License

Spectrum Client is licensed under [Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International](LICENSE).
Noncommercial redistribution and renamed forks are allowed. Shared forks must
credit Spectrum Development, identify their changes, and follow the ShareAlike
terms. Commercial redistribution requires separate permission.
