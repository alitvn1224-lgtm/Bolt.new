#!/usr/bin/env bash
set -euo pipefail

if [[ "$(dpkg --print-architecture)" != "arm64" ]]; then
  echo "This bootstrap is intended for Oracle Ampere A1 Ubuntu ARM64." >&2
  exit 1
fi
if [[ $EUID -ne 0 ]]; then
  echo "Run with sudo." >&2
  exit 1
fi

export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y ca-certificates curl gnupg openssl

install -d -m 0755 /etc/apt/keyrings
curl -fsSL https://sing-box.app/gpg.key -o /etc/apt/keyrings/sagernet.asc
chmod a+r /etc/apt/keyrings/sagernet.asc
cat >/etc/apt/sources.list.d/sagernet.sources <<'EOF'
Types: deb
URIs: https://deb.sagernet.org/
Suites: *
Components: *
Enabled: yes
Signed-By: /etc/apt/keyrings/sagernet.asc
EOF
apt-get update
apt-get install -y sing-box

UUID="$(sing-box generate uuid)"
KEYPAIR="$(sing-box generate reality-keypair)"
PRIVATE_KEY="$(printf '%s\n' "$KEYPAIR" | awk '/PrivateKey:/ {print $2; exit}')"
PUBLIC_KEY="$(printf '%s\n' "$KEYPAIR" | awk '/PublicKey:/ {print $2; exit}')"
SHORT_ID="$(openssl rand -hex 8)"
PUBLIC_IP="$(curl -4fsS https://api.ipify.org)"

if [[ -z "$PRIVATE_KEY" || -z "$PUBLIC_KEY" || -z "$PUBLIC_IP" ]]; then
  echo "Could not generate keys or detect public IPv4." >&2
  exit 1
fi

install -d -m 0700 /etc/sing-box
cat >/etc/sing-box/config.json <<EOF
{
  "log": { "level": "info", "timestamp": true },
  "inbounds": [{
    "type": "vless",
    "tag": "vless-reality-in",
    "listen": "::",
    "listen_port": 443,
    "users": [{ "uuid": "$UUID", "flow": "xtls-rprx-vision" }],
    "tls": {
      "enabled": true,
      "server_name": "www.microsoft.com",
      "reality": {
        "enabled": true,
        "handshake": { "server": "www.microsoft.com", "server_port": 443 },
        "private_key": "$PRIVATE_KEY",
        "short_id": ["$SHORT_ID"]
      }
    }
  }],
  "outbounds": [{ "type": "direct", "tag": "direct" }]
}
EOF
chmod 0600 /etc/sing-box/config.json

cat >/root/rahgozar-client.json <<EOF
{
  "log": { "level": "warn" },
  "inbounds": [{
    "type": "tun",
    "tag": "tun-in",
    "interface_name": "tun0",
    "inet4_address": "172.19.0.1/30",
    "mtu": 1400,
    "auto_route": true,
    "strict_route": true
  }],
  "outbounds": [{
    "type": "vless",
    "tag": "proxy",
    "server": "$PUBLIC_IP",
    "server_port": 443,
    "uuid": "$UUID",
    "flow": "xtls-rprx-vision",
    "tls": {
      "enabled": true,
      "server_name": "www.microsoft.com",
      "utls": { "enabled": true, "fingerprint": "chrome" },
      "reality": {
        "enabled": true,
        "public_key": "$PUBLIC_KEY",
        "short_id": "$SHORT_ID"
      }
    }
  }],
  "route": { "auto_detect_interface": true, "final": "proxy" }
}
EOF
chmod 0600 /root/rahgozar-client.json

sing-box check -c /etc/sing-box/config.json
systemctl enable sing-box
systemctl restart sing-box

echo
echo "sing-box service status:"
systemctl --no-pager --full status sing-box || true
echo
echo "Client profile saved at /root/rahgozar-client.json (keep it secret)."
echo "Public endpoint: $PUBLIC_IP:443"
echo "Ensure OCI ingress TCP/443 is allowed before testing."
