#!/bin/bash
# Real multicast discovery test (no root, nothing reaches a real network): this script re-runs itself in a private
# user + network namespace, makes a second network namespace "b" joined by a veth pair (10.77.0.1 <-> 10.77.0.2), and
# runs NetnsDiscoveryTest with the Kotlin engine here and the peers in "b".
#   SENDCTRL_LINUX_PEER=<sendctrl built with --features testhooks> LOCALSEND_CLI=<localsend-cli> scripts/netns-discovery.sh
set -e
if [ -z "$IN_NETNS" ]; then
    exec env IN_NETNS=1 unshare -rnm bash "$0" "$@"
fi
mount -t tmpfs none /run
mkdir -p /run/netns
ip link set lo up
ip netns add b
ip link add va type veth peer name vb
ip link set vb netns b
ip addr add 10.77.0.1/24 dev va
ip link set va up multicast on
ip netns exec b sh -c 'ip addr add 10.77.0.2/24 dev vb; ip link set vb up multicast on; ip link set lo up'
sleep 2
cd "$(dirname "$0")/.."
# Gradle runs as "root" in the user namespace: keep it on your own Gradle home.
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}" GRADLE_OPTS="$GRADLE_OPTS -Duser.home=$HOME"
SENDCTRL_NETNS_EXEC="ip netns exec b" ./gradlew --no-daemon --offline -q testDebugUnitTest --tests '*NetnsDiscoveryTest' "$@"
