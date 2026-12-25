# Changelog

## 1.11.0

- Minecraft 1.8.9 support (Forge): friends, chats, calls, world hosting, wardrobe, capes, badges, screenshots and CraftShot, together with friends on every other version.
- New "Host World" menu in the pause menu instead of the greyed-out LAN button: start and stop hosting, copy the address, see who joined, teleport to players or kick them, allow commands for yourself or everyone, and set the default game mode.
- If your account is banned, a notice on the title screen now tells you so, with the reason and the end of the ban as soon as CraftShot sends them, and a link to our Discord where you can create a ticket.
- New license: all rights reserved instead of CC0. Playing, modpacks and videos stay allowed.

## 1.10.1

- Friends, requests, chats, world invites and online status now update live instead of being checked every few seconds. The friends menu is up to date as soon as you open it.
- "Now playing on ..." notifications arrive within seconds when a friend joins or switches servers.
- Lost connections are noticed faster, and missed messages are loaded once you are back online.
- World invites can no longer be sent to friends who are playing without CraftProxy, as they would never see them.
- The chat with the CraftProxy developer is now labelled as such instead of looking like a regular friend.
- Fixed: friends kept seeing you on a server after you had left it.

## 1.10.0

- New look for every CraftProxy menu: black, calm surfaces with thin lines, a smooth font, rounded corners and new icons that stay sharp at every GUI scale.
- NeoForge 1.21.1 and Forge 1.20.1 support.
- Settings: rows are grouped, and the options of a category are easier to scan.
- Social: the sidebar, group view, chat header and call bar were rebuilt with even spacing.
- Fixed: capes were missing and the wardrobe preview was wrong on 1.20.1 and 1.21.1.
- Fixed: settings categories no longer overlap the legal links in small windows.

## 1.9.1

- Minecraft 26.4.1 support.

## 1.9.0

- Chat: collapse the sidebar to a narrow rail of chat avatars with unread counts, so the chat gets more room.
- Message search: Ctrl+F or the magnifier searches the open chat, with highlighted matches you can step through. The sidebar search also finds messages in all your chats. Scrolling up now loads older messages.
- Call log: calls leave a line in their chat (missed, declined, ended with the length). Missed calls show a toast.
- Toasts when friends start or close Minecraft, or switch servers.
- Screenshot editor: new tools for highlighter, arrows, text, shapes (rectangle, ellipse, triangle, star) and censoring (pixelate, blur, black out). Shapes, arrows and text stay editable until you save.
- Settings: a search bar that finds every setting by name or description.
- Fixed: tooltips from the chat no longer show on top of the emoji picker.

## 1.8.1

- Minecraft 26.4 support.
- Typing in a menu's text field no longer opens CraftProxy menus through their hotkeys, e.g. in the add-friend field of the vanilla friends menu.

## 1.8.0

- Voice calls with friends and groups, right from the chat: no push to talk, your microphone sends when you speak. A call bar in the chat and an overlay in game show who is in the call and who is speaking, with their skin heads. Calls are end to end encrypted.
- Mute, deafen and hang up from the call bar or with optional hotkeys. Scroll over a member to change their volume, up to 200 %.
- Voice messages: record up to 60 seconds with the microphone button in the chat and play them in the message.
- New "Voice" settings: choose your microphone, test it with a recording you hear back, and set how loud you have to speak before the call picks you up. The in-game call overlay can be turned off in Settings > Interface.

## 1.7.0

- CraftShot in game: press J, or use the new button in the title and pause menus, to open your feed, explore, the posts from the server you are on, notifications, search and your profile without leaving Minecraft.
- Like, comment, reply, repost, save and report posts, write text posts, edit or delete your own, and follow players. Profiles show the 3D skin, online status, bio, links and posts.
- Toasts for new comments, mentions and followers on CraftShot. Turn them off in Settings > Notifications.
- Post screenshots straight from the screenshot manager: pick up to 10 and add a caption. Uploads now open in game instead of the browser.
- Emoji in chat, with a picker and color emoji that show everywhere in the game.
- React to messages, report messages and players, join the server a friend is playing on, and send a screenshot to a friend or group without posting it publicly.
- CraftProxy now updates itself: new versions are downloaded from Modrinth in the background and installed when you close Minecraft. Turn it off in Settings > Updates.
- New privacy setting "CraftShot usage data": CraftShot measures how long you look at posts in game to rank your feed. Turn it off and nothing is measured or sent.
- The settings link the imprint and the privacy policies of CraftProxy and CraftShot.
- On Windows, messages and world invites while Minecraft is in the background now play a short sound instead of a "Windows PowerShell" notification. The setting is now called "Background alerts".
- The in-game CraftShot fits small screens and high GUI scales.

## 1.6.0

- New screenshot manager: browse all your screenshots in game, view them large with zoom and pan, and step through them with the arrow keys. Open it from the title screen, the pause menu, an optional hotkey or the new [Open] link on the "Saved screenshot" chat message.
- Edit screenshots: crop them and draw on them in a few colors and brush sizes, with undo. Edits are saved as a copy next to the original unless you choose to overwrite it.
- Delete screenshots right from the manager. They go to the system trash, so you can get them back.
- Upload screenshots to CraftShot from the manager or with the [Upload] link on the "Saved screenshot" message. The link is copied for you, and CraftProxy remembers which screenshots are already uploaded.
- Group chats, plus a group of its own for every world you host.
- Friends and groups share one chat list, newest conversation first, with filter chips for all chats, online friends and groups.
- See when a friend is AFK and which server they play on.
- New option to see your own name tag in third person.
- CraftShot no longer sends you push notifications while you are actively playing.

## 1.5.1

- The tunnel now connects to its own address, tunnel.craftproxy.net. Older versions will stop being able to host worlds soon, so please update.

## 1.5.0

- Edit and delete your own direct messages: hover a message or right-click it. Deleted messages stay as a placeholder.
- Select text in messages with the mouse like anywhere else: drag, double-click a word, triple-click a line, Ctrl+C to copy.
- Links in messages are clickable and the first one gets a preview card. Right-click a link to open or copy it.
- System notifications for new messages and world invites while Minecraft is in the background (Windows, macOS, Linux). Turn them off in Settings > Notifications.
- On Windows, the Minecraft taskbar button shows how many messages, friend requests and invites are waiting.
- If logging in to CraftProxy fails, the mod now keeps trying instead of leaving you offline until the next restart, and tells you in chat.
- The tunnel tries a failed login again a few times before it gives up with a clear message.
- The first click on Invite now sends the invite, even while the tunnel is still starting.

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
