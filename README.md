# MinePhone 0.1 (Fabric, Minecraft 1.21.11)

    mod  <-- HTTPS, polled every 3 s -->  backend (Python + SQLite)  <-->  other mods

## Build the JAR
Push this folder to a GitHub repo, open Actions, download `minephone-jar`.
Or locally (JDK 21, a current Gradle): `gradle -p mod build`. Install it with Fabric API.

## Run the backend
`cd backend && python3 server.py` (listens on 127.0.0.1:8080).
For other players, put it behind an HTTPS reverse proxy (e.g. Caddy:
`caddy reverse-proxy --from phone.example.com --to :8080`) and put that URL in
each player's `config/minephone.txt`. No official hosted service exists yet.

## Test in game
Two accounts, any two servers: press M, Connect. A types B's name + Enter.
B clicks Accept. Chat. Close B, send from A, reopen B and Connect: it arrives.

## Status
| Feature | State |
|---|---|
| Sign-in, contacts, texts, offline delivery, blocking (API) | Written; backend tested with a stand-in for Mojang |
| Mod JAR | Not yet compiled or run |
| Block button, history past 200 per sync (catches up over polls) | UI not done / paged |
| Photos, gallery, calls, video, notifications, settings, held 3D phone | Not built |

Next stages: held phone and home screen like the reference, photos, then voice/video (WebRTC + TURN).

## Troubleshooting
"Mojang sign-in failed": needs an online-mode account. "Cannot reach backend": check the URL and firewall.
Server rules still apply on any server you join.
