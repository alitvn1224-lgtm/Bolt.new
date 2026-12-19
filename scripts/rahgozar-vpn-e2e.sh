#!/usr/bin/env bash
set -euo pipefail

# Keep this in one file: the emulator action executes script commands in separate shells.
# Run a real VLESS server on the GitHub runner. Android emulator reaches the
# host through 10.0.2.2. This exercises the actual VpnService TUN, libbox,
# protected outbound socket, VLESS handshake, DNS and HTTPS traffic.

curl -fsSL "https://github.com/SagerNet/sing-box/releases/download/v1.14.7/sing-box-1.14.7-linux-amd64.tar.gz" -o /tmp/sing-box-ci.tar.gz
mkdir -p /tmp/sing-box-ci
tar -xzf /tmp/sing-box-ci.tar.gz -C /tmp/sing-box-ci
find /tmp/sing-box-ci -maxdepth 3 -print | head -40

SING_BOX="/tmp/sing-box-ci/sing-box-1.14.7-linux-amd64/sing-box"
ls -l "$SING_BOX"
test -f "$SING_BOX"
chmod +x "$SING_BOX"

UUID="11111111-1111-4111-8111-111111111111"
cat > /tmp/sing-box-ci-server.json <<JSON
{
  "log": {"level": "info", "timestamp": true},
  "inbounds": [{
    "type": "vless",
    "tag": "ci-vless",
    "listen": "0.0.0.0",
    "listen_port": 23456,
    "users": [{"uuid": "$UUID"}]
  }],
  "outbounds": [{"type": "direct", "tag": "direct"}],
  "route": {"final": "direct"}
}
JSON

"$SING_BOX" check -c /tmp/sing-box-ci-server.json

# Validate the same client-side DNS, route, TUN and VLESS structure generated
# by SingBoxEngine before attempting Android startup.
cat > /tmp/sing-box-ci-client.json <<JSON
{
  "log": {"level": "debug"},
  "dns": {
    "servers": [
      {
        "type": "https", "tag": "dns-bootstrap", "server": "1.1.1.1",
        "server_port": 443, "path": "/dns-query",
        "tls": {"enabled": true, "server_name": "cloudflare-dns.com"},
        "detour": "direct"
      },
      {
        "type": "https", "tag": "dns-remote", "server": "1.1.1.1",
        "server_port": 443, "path": "/dns-query",
        "tls": {"enabled": true, "server_name": "cloudflare-dns.com"},
        "detour": "proxy"
      }
    ],
    "final": "dns-remote",
    "timeout": "5s",
    "cache_capacity": 4096
  },
  "inbounds": [{
    "type": "tun", "tag": "tun-in", "interface_name": "rahgozar0",
    "address": ["172.19.0.1/30", "fdfe:dcba:9876::1/126"],
    "mtu": 1400, "auto_route": true, "strict_route": true, "stack": "system"
  }],
  "outbounds": [
    {
      "type": "vless", "tag": "proxy", "server": "10.0.2.2.nip.io",
      "server_port": 23456, "uuid": "$UUID", "packet_encoding": "xudp"
    },
    {"type": "direct", "tag": "direct"},
    {"type": "block", "tag": "block"}
  ],
  "route": {
    "final": "proxy",
    "auto_detect_interface": true,
    "default_domain_resolver": "dns-bootstrap"
  }
}
JSON
"$SING_BOX" check -c /tmp/sing-box-ci-client.json
"$SING_BOX" run -c /tmp/sing-box-ci-server.json > /tmp/sing-box-ci-server.log 2>&1 &
SERVER_PID=$!
ADB_LOGCAT_PID=""

cleanup() {
  if [[ -n "$ADB_LOGCAT_PID" ]]; then
    kill "$ADB_LOGCAT_PID" 2>/dev/null || true
  fi
  kill "$SERVER_PID" 2>/dev/null || true
}
trap cleanup EXIT

# Confirm the local VLESS listener is accepting TCP connections.
python3 - <<'PY'
import socket
import time
for _ in range(20):
    try:
        with socket.create_connection(("127.0.0.1", 23456), timeout=1):
            print("Local VLESS listener is reachable.")
            break
    except OSError:
        time.sleep(0.25)
else:
    raise SystemExit("Local VLESS listener did not start.")
PY

APK="$(find apk -type f -name 'app-x86_64-debug.apk' -print -quit)"
test -n "$APK"
test -s "$APK"
echo "Installing emulator APK: $APK"
adb install -r "$APK"
adb shell pm clear app.rahgozar
adb logcat -c
adb logcat -v time > /tmp/rahgozar-full-logcat.log 2>&1 &
ADB_LOGCAT_PID=$!

TEST_URI="vless://$UUID@10.0.2.2.nip.io:23456?encryption=none&type=tcp#ci-e2e"
adb shell am start -W -n app.rahgozar/.android.VpnE2eTestActivity --es server_uri "$TEST_URI"

# Approve Android's VPN consent dialog by finding its affirmative button in
# the accessibility hierarchy instead of relying on fixed screen coordinates.
for attempt in $(seq 1 30); do
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  adb shell cat /sdcard/window.xml > /tmp/rahgozar-window.xml 2>/dev/null || true
  COORDS="$(python3 - <<'PY'
import re
import xml.etree.ElementTree as ET
try:
    root = ET.parse("/tmp/rahgozar-window.xml").getroot()
    for node in root.iter("node"):
        label = (node.attrib.get("text") or node.attrib.get("content-desc") or "").strip().lower()
        if label in {"ok", "allow", "allow vpn", "connect"}:
            match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
            if match:
                x1, y1, x2, y2 = map(int, match.groups())
                print((x1 + x2) // 2, (y1 + y2) // 2)
                break
except Exception:
    pass
PY
  )"
  if [[ -n "$COORDS" ]]; then
    read -r X Y <<< "$COORDS"
    adb shell input tap "$X" "$Y"
    echo "Approved Android VPN consent dialog."
    break
  fi
  if grep -q "RAHGOZAR_E2E_PASS" /tmp/rahgozar-full-logcat.log 2>/dev/null; then
    break
  fi
  sleep 1
done

for attempt in $(seq 1 100); do
  if grep -q "RAHGOZAR_E2E_PASS" /tmp/rahgozar-full-logcat.log; then
    echo "Real VLESS-to-HTTPS VPN end-to-end test passed."
    grep -E "RahgozarE2E|SingBoxEngine|libbox|AndroidRuntime|VpnService" /tmp/rahgozar-full-logcat.log | tail -n 250 || true
    adb shell am start -W -n app.rahgozar/.android.MainActivity
    sleep 5
    adb shell pidof app.rahgozar
    if adb logcat -d -v threadtime | grep -E "FATAL EXCEPTION|Fatal signal [0-9]+"; then
      exit 1
    fi
    exit 0
  fi
  if grep -q "RAHGOZAR_E2E_FAIL" /tmp/rahgozar-full-logcat.log; then
    echo "VPN end-to-end test failed:"
    grep -E "RahgozarE2E|SingBoxEngine|libbox|AndroidRuntime|VpnService" /tmp/rahgozar-full-logcat.log | tail -n 250 || true
    echo "Local sing-box server log:"
    cat /tmp/sing-box-ci-server.log
    adb logcat -d -v threadtime | tail -n 300
    exit 1
  fi
  sleep 1
done

echo "Timed out waiting for real VPN tunnel verification."
grep -E "RahgozarE2E|SingBoxEngine|libbox|AndroidRuntime|VpnService" /tmp/rahgozar-full-logcat.log | tail -n 250 || true
echo "Local sing-box server log:"
cat /tmp/sing-box-ci-server.log
adb logcat -d -v threadtime | tail -n 300
exit 1
