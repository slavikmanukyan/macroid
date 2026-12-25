# Tailscale setup

Macroid uses [Tailscale](https://tailscale.com/) as its private network. Both devices must be on the **same tailnet** before you pair them. All names and addresses below are examples.

## 1. Create or join a tailnet

1. [Install Tailscale](https://tailscale.com/download) on the Mac and sign in.
2. Install Tailscale on the Android phone and sign in with the **same tailnet** (same account, or an invited user on that tailnet).
3. In the Tailscale admin console, confirm both devices show as **connected**.

You should see MagicDNS names similar to:

```
my-mac.tailnet.ts.net
my-phone.tailnet.ts.net
```

and CGNAT addresses in `100.64.0.0/10`, for example `100.64.0.10`. **Do not paste your real names or IPs into GitHub issues.**

## 2. Keep MagicDNS on

In the admin console, leave **MagicDNS** enabled, which is the default. The phone finds the Mac by name, for example `my-mac.tailnet.ts.net`.

> [!IMPORTANT]
> The Android app **requires** MagicDNS. Android can limit unencrypted connections to a domain such as `*.ts.net`, but not to a range of IP addresses, so the app does not connect to raw `100.x` addresses. WireGuard still encrypts all of this traffic.

HTTPS is not needed. If you prefer it, `wss://` works with a certificate from `tailscale cert`.

## 3. Check connectivity

On the Mac:

```bash
tailscale status
tailscale ping my-phone
```

The Mac should also appear in the Tailscale app on the phone.

If the ping fails, Macroid cannot connect either. Check that both devices are signed in, that their keys have not expired, that Tailscale DNS is in use, and that your access rules allow the connection.

## 4. Access rules

A default tailnet needs no changes. If you use custom ACLs, allow TCP **17490** from the phone to the Mac:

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

To be stricter, tag the two devices and use the tags for `src` and `dst`.

## 5. Run Macroid

1. Open Macroid on the Mac. It listens on port `17490` of the Tailscale interface.
2. Check that it answers on the Mac:

   ```bash
   curl -sS http://127.0.0.1:17490/v1/health
   ```

   And from another device on the tailnet:

   ```bash
   curl -sS http://my-mac.tailnet.ts.net:17490/v1/health
   ```

3. On the Mac, choose **Pair a Phone…**. On the phone, scan the QR code, or enter the name and 6-digit code by hand.
4. Keep Tailscale connected on both devices.

## 6. Troubleshooting

| What you see | Likely cause and fix |
| --- | --- |
| **Mac unreachable** on the phone | Tailscale is off on one device, the Mac is asleep, or Macroid is not running |
| `403 not_on_tailnet` | The request did not come through Tailscale. Turn Tailscale on. |
| Connection times out | Access rules block port 17490, or Tailscale is disconnected |
| The name does not resolve | MagicDNS is off. Turn it on in the admin console. |
| An IP address is rejected on the phone | Expected. Use the MagicDNS name, such as `my-mac.tailnet.ts.net`. |
| Pairing fails | The code expired after 5 minutes or was mistyped. Generate a new one. |
| Sync stops in the background | Allow Macroid's notifications. Android needs one to keep the connection open. |

## 7. Stay safe

- Do not forward port 17490 on your router.
- Do not put Tailscale auth keys, real device names or addresses in issues, screenshots or commits.

`GET /v1/health` answers without authentication on purpose, so you can check that the app is running. It is reachable only on your tailnet. Everything else requires pairing.
