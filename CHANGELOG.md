# Changelog

## 1.4.1

- Fixed login and tunnels failing with "Auth failed" when Minecraft is started through a launcher sandbox, such as the Modrinth app's sandbox.

## 1.4.0

- See who you can message: players with CraftProxy get the CraftProxy logo next to their name in the tab list and above their head, players with the CraftShot mod or the LabyMod addon the CraftShot logo.
- The social menu lists these players under "On this server", so you can message them or add them as a friend right away.
- Your own badge is on by default. Hide it with "Show my CraftProxy badge", or hide everyone else's with "Show CraftProxy badges".
- Safer login: CraftProxy now logs you in with a one-time code from its servers, so a Minecraft server you join can no longer reuse your login.

## 1.3.0

- New settings screen: appear offline, Discord Rich Presence (and whether it shows the server address), message and world invite notifications, showing your own or other players' capes, and the menu buttons. Saved in `config/craftproxy.json`.
- Open the settings from the title screen, the pause menu, the Social and Wardrobe menus or an optional hotkey.
- The title screen and pause menu now show labeled CraftProxy buttons. Prefer the small icons? Turn on "Compact menu buttons".
- Fixed a tunnel reconnect loop when hosting again while an old tunnel was still around.
- Hosting now works when the world was already opened to LAN on its own port.

## 1.2.2

- Player heads and skins in the social menu, chat and toasts load instantly from a local cache instead of showing Steve.
- Changed skins are picked up when you share a server with that player.
- Redeem promo codes in the wardrobe.
- CraftProxy capes now also show on the elytra (1.21.9+).

## 1.2.1

- Multi-version support via Stonecutter: Minecraft 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3.
