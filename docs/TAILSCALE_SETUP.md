# Tailscale setup (macOS + Android)

Macroid does not replace Tailscale. Both devices must already be nodes on the **same tailnet**. This guide uses only generic names.

Official installers: [https://tailscale.com/download](https://tailscale.com/download)

## 1. Create or join a tailnet

1. Install Tailscale on the Mac and sign in.
2. Install Tailscale on the Android phone and sign in with the **same tailnet** (same account, or an invited user on that tailnet).
3. In the Tailscale admin console, confirm both devices show as **connected**.

You should see MagicDNS names similar to:

```
my-mac.tailnet.ts.net
my-phone.tailnet.ts.net
```

and CGNAT addresses in `100.64.0.0/10`, for example `100.64.0.10`. **Do not paste your real names or IPs into GitHub issues.**

## 2. Enable MagicDNS (recommended)

In the admin console, keep **MagicDNS** enabled so Macroid can dial `my-mac.tailnet.ts.net` instead of a CGNAT literal. HTTPS certificates are **not** required for v1 (WireGuard encrypts).

## 3. Check connectivity

On the Mac:

```bash
tailscale status
tailscale ping my-phone
```

From a terminal that can reach the tailnet, the phone should ping the Mac’s MagicDNS name. Android’s Tailscale app should list the Mac as a peer.

If `tailscale ping` fails, Macroid will not connect. Fix Tailscale first (ACLs, subnet routers, “use Tailscale DNS”, expired key).

## 4. ACLs

Default tailnets allow node-to-node traffic. If you use custom ACLs, allow TCP **17490** between the phone and the Mac. Example (generic):

```json
{
  "acls": [
    {
      "action": "accept",
      "src": ["autogroup:member"],
      "dst": ["autogroup:member:17490"]
    }
  ]
}
```

Tighten `src` / `dst` to tags if you tag `tag:macroid-host` and `tag:macroid-phone`.

## 5. Run Macroid

1. Start the macOS app. It should bind `17490` on the Tailscale interface.
2. Confirm health from the Mac itself:

   ```bash
   curl -sS http://127.0.0.1:17490/v1/health
   ```

   From another tailnet node (example):

   ```bash
   curl -sS http://my-mac.tailnet.ts.net:17490/v1/health
   ```

3. Open Macroid on Android, scan the QR (or enter host + 6-digit code).
4. Keep Tailscale connected on both devices while syncing.

## 6. Common failures

| Symptom | Likely cause |
| --- | --- |
| `403 not_on_tailnet` | Request did not arrive from `100.64.0.0/10` (VPN off, wrong NIC) |
| Connection timeout | ACL blocks 17490, Tailscale disconnected, or host bound to loopback only |
| MagicDNS does not resolve | MagicDNS disabled; fall back to the CGNAT literal shown in Tailscale |
| Pairing 401 | Code expired (300s) or mistyped; generate a new one |
| Android cannot keep syncing in background | Foreground service not started / notification permission denied |

## 7. What not to do

- Do not port-forward 17490 on your router.
- Do not put Tailscale auth keys into this repository, screenshots in issues, or chat logs.
- Do not disable Tailscale’s encryption or use “exit node only” in a way that drops node-to-node paths.

When Macroid is running, `GET /v1/health` is unauthenticated **by design** (liveness). Clipboard and pairing endpoints are not.
