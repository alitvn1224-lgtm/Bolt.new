# Oracle Always Free relay bootstrap (experimental)

This directory prepares a **single-owner test relay** on an Oracle Cloud Always Free ARM VM. It does not create an Oracle account or VM for you, and it does not make the Rahgozar Android app engine-integrated.

## Cost and account caveats

Oracle documents an Always Free allowance equivalent to 2 OCPUs and 12 GB RAM for Ampere A1, for the life of an account. Account verification can require a payment card. Stay strictly within resources labelled **Always Free**; do not upgrade to Pay As You Go. Capacity is not guaranteed and an instance can be unavailable in a region.

Official terms: https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm

## Create the VM

1. Create an Oracle Cloud Free Tier account and select your home region.
2. Create an Ubuntu 22.04/24.04 ARM (aarch64) VM using only an Always Free eligible shape. Start with 1 OCPU / 6 GB RAM.
3. Assign a public IPv4 address.
4. In the VM's subnet security list (and any network security group), allow **TCP 22** from your own IP and **TCP 443** from the Internet. Do not expose SSH to everyone.
5. Connect with SSH, copy `bootstrap.sh` to the VM, then run:

```bash
chmod 700 bootstrap.sh
sudo ./bootstrap.sh
```

The script installs sing-box from the official SagerNet APT repository, creates a VLESS + REALITY server profile, enables its systemd service, and writes a matching client profile to `/root/rahgozar-client.json`. Retrieve that file over your authenticated SSH session and keep it private. Never commit it, its UUID, or its private key to Git.

Official sing-box install instructions: https://sing-box.sagernet.org/installation/package-manager/

## Important limitations

- This is one personal test node, **not** a public volunteer relay network. Do not distribute its profile publicly; anyone who obtains it can consume its bandwidth and expose the operator to abuse.
- Oracle Always Free capacity, bandwidth, and availability are not a production SLA. Monitor usage and billing in the Oracle console.
- VLESS + REALITY is a transport option, not a guarantee of bypass or anonymity. Networks may block it; test legally and safely.
- This server bootstrap does **not** integrate libbox into Android. The current Android app still contains `NoopEngine` / simulated transports; it will not connect to this server until the native libbox engine, profile import, and VPN service lifecycle are implemented and device-tested.
- No server has been provisioned by this repository change. Provisioning requires the account owner to accept Oracle's terms and create the VM.

