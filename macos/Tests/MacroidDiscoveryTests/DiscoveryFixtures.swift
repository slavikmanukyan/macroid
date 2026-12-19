import Foundation

enum DiscoveryFixtures {
    /// Generic `tailscale status --json` with trailing-dot MagicDNS names.
    static let runningStatusJSON = """
    {
      "BackendState": "Running",
      "Self": {
        "ID": "n-self",
        "HostName": "my-mac",
        "DNSName": "my-mac.tailnet.ts.net.",
        "OS": "macOS",
        "TailscaleIPs": ["100.64.0.10", "fd7a:115c:a1e0::10"],
        "Online": true
      },
      "Peer": {
        "nodekey:phone": {
          "ID": "n-phone",
          "HostName": "my-phone",
          "DNSName": "my-phone.tailnet.ts.net.",
          "OS": "android",
          "TailscaleIPs": ["100.127.255.255", "fd7a:115c:a1e0::11"],
          "Online": true
        },
        "nodekey:offline": {
          "ID": "n-offline",
          "HostName": "offline-peer",
          "DNSName": "offline-peer.local.",
          "OS": "android",
          "TailscaleIPs": ["100.64.0.0"],
          "Online": false
        },
        "nodekey:linux": {
          "ID": "n-linux",
          "HostName": "build-box",
          "DNSName": "build-box.local",
          "OS": "linux",
          "TailscaleIPs": ["100.64.0.0", "100.63.0.10", "100.128.0.10", "100.64.0.999"],
          "Online": true
        }
      }
    }
    """

    static let stoppedStatusJSON = """
    {
      "BackendState": "Stopped",
      "Self": {
        "ID": "n-self",
        "HostName": "my-mac",
        "DNSName": "my-mac.tailnet.ts.net.",
        "OS": "macOS",
        "TailscaleIPs": ["100.64.0.10"],
        "Online": false
      },
      "Peer": {}
    }
    """

    static let invalidJSON = "{ not json"

    /// Peer map entry with neither `ID` nor `PublicKey`; parser should use the dictionary key.
    static let peerMissingIDJSON = """
    {
      "BackendState": "Running",
      "Self": {
        "ID": "n-self",
        "HostName": "my-mac",
        "DNSName": "my-mac.tailnet.ts.net.",
        "OS": "macOS",
        "TailscaleIPs": ["100.64.0.10"],
        "Online": true
      },
      "Peer": {
        "nodekey:missing-id": {
          "HostName": "my-phone",
          "DNSName": "my-phone.tailnet.ts.net.",
          "OS": "android",
          "TailscaleIPs": ["100.127.255.255"],
          "Online": true
        }
      }
    }
    """

    static let selfWithoutTailscaleAddressJSON = """
    {
      "BackendState": "Running",
      "Self": {
        "ID": "n-self",
        "HostName": "my-mac",
        "DNSName": "my-mac.local",
        "OS": "macOS",
        "TailscaleIPs": ["192.168.1.10"],
        "Online": true
      },
      "Peer": {}
    }
    """
}
