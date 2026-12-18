#!/bin/sh
# dockerd with the MTU of the box; host-gateway of its containers is the machine running it
set -e

host_ip=$(getent ahostsv4 host.docker.internal | awk '{ print $1; exit }')

# lower than 1500 on some networks
mtu=$(cat /sys/class/net/eth0/mtu 2>/dev/null || echo 1500)
exec dockerd-entrypoint.sh dockerd --host=unix:///var/run/docker.sock --mtu="$mtu" \
    --default-network-opt=bridge=com.docker.network.driver.mtu="$mtu" ${host_ip:+--host-gateway-ip="$host_ip"} "$@"
