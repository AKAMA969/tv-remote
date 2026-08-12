# TV Remote

An Android app that controls a Sony Bravia (or any Android TV / Google TV) over
your home Wi-Fi.

It speaks **Android TV Remote v2** — the same protocol Google's own remote and the
third-party TV remote apps use. Nothing needs to be enabled on the TV: the service
listens on ports 6466/6467 out of the box, and pairing is confirmed by a six-digit
code shown on screen.

## Why not Sony's IP Control API

Sony Bravias also expose a REST/SOAP "IP Control" API on port 80, authenticated by a
pre-shared key. It is simpler, but **the menu that enables it (Settings → Network →
Home Network Setup → IP Control) is absent from recent Google TV firmware**, and
without it every request returns `403 Forbidden` no matter what key you send. That
is why this app uses the v2 protocol instead — it depends on no TV-side setting.

Verified on a `KD-75X8000H` whose firmware has no IP Control menu.

## Install

**[⬇ Download the latest APK](https://github.com/Gatuque/tv-remote/releases/latest)** —
grab `app-release.apk` from the Assets list.

On the phone:

1. Open the downloaded file. Android will ask to allow installing from this source —
   allow it (Settings → Apps → Special access → Install unknown apps).
2. Tap **Install**.

The phone must be on the same Wi-Fi as the TV. Each phone pairs separately, so every
family member enters their own code the first time.

Tested on Android 14/15. Requires Android 8.0 or newer.

## Setup

1. Open the app. It scans the network and finds the TV over SSDP.
2. Tap **Pair with TV**.
3. Type the six-digit code the TV displays.

The TV then shows "Paired successfully" and the remote appears. Pairing is
remembered, so this is a one-time step.

Give the TV a DHCP reservation on your router — otherwise its IP eventually changes
and the app can no longer find it.

## Building and installing

Requires JDK 17 and the Android SDK (platform 35, build-tools 35).

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
gradle assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## How it works

Two TLS connections, both authenticated with a client certificate the app generates
on first run and stores in `files/atv_client.p12`:

| Port | Purpose |
|---|---|
| 6467 | Pairing. Exchanges options, then proves knowledge of the on-screen code. |
| 6466 | Remote. Key presses, app launches, power state. |

Messages are protobuf, each framed by a varint length prefix. The app hand-encodes
the dozen messages it needs (`Protobuf.kt`) rather than pulling in a protobuf
runtime and codegen step.

### Pairing, and why it is secure without certificate validation

The TV presents a self-signed certificate, so ordinary chain validation cannot
apply. Trust comes from the code instead: both sides hash

```
SHA-256( client modulus ‖ client exponent ‖ server modulus ‖ server exponent ‖ code[2:] )
```

and the first byte of the code is a checksum of that digest. An attacker who
substituted a certificate could not produce a matching hash. The check also means a
mistyped code is caught locally, before anything is sent.

### Key presses

Keys are Android keycodes (`KEYCODE_DPAD_UP` = 19, `KEYCODE_HOME` = 3, …) carried in
`RemoteKeyInject`. HDMI inputs use `KEYCODE_TV_INPUT_HDMI_1..4`; Netflix and YouTube
use `RemoteAppLinkLaunchRequest` with a deep link.

### Design notes

- **Writes never touch the UI thread.** Socket writes go through a single-threaded
  executor. Android kills network I/O on the main thread with
  `NetworkOnMainThreadException`, and because the send path swallowed that
  exception, every key press was silently discarded while the connection looked
  perfectly healthy. The executor is also what keeps presses in order.
- **Pings must be answered.** The TV pings every ~5s and drops clients that go
  quiet, so a reader loop runs for the life of the connection.
- **The handshake is bounded.** Without a read timeout, a TV that never completes
  the exchange leaves the UI stuck on "Connecting" forever.
- **Power is not a toggle in the UI, but is on the wire.** `KEYCODE_POWER` toggles,
  so ON/OFF only send when the TV's reported state differs from the one asked for.

## Layout

```
app/src/main/java/com/gatu/tvremote/
  MainActivity.kt          entry point, setup-vs-remote routing
  RemoteViewModel.kt       state, connection lifecycle, pairing flow
  data/
    TvDiscovery.kt         SSDP discovery, with a subnet-sweep fallback
    SettingsStore.kt       DataStore-backed host + paired flag
    atv/
      AtvPairing.kt        pairing handshake (port 6467)
      AtvRemoteClient.kt   remote channel + keycodes (port 6466)
      AtvCertificate.kt    client identity, generated once and kept
      AtvTls.kt            TLS setup, peer certificate capture
      Protobuf.kt          minimal protobuf encoder/decoder and framing
  ui/                      Compose screens
```

## Troubleshooting

| Symptom | Cause |
|---|---|
| "The TV no longer trusts this app" | The TV forgot the certificate — pair again |
| "Cannot reach the TV" | Phone on a different Wi-Fi/VLAN, or the TV's IP changed |
| No TVs found when scanning | Multicast blocked; the subnet sweep should catch it, or type the IP by hand |
| Keys do nothing, but status is connected | Check logcat for `send failed` — `adb logcat -s TvRemote` |

Discovery finds the TV by its UPnP description at `/sony/webapi/ssdp/dd.xml`, which
is served without authentication even when IP Control is unavailable.
