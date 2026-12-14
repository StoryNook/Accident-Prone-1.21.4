#!/bin/bash
# Smoke test with the scripted test player (Mineflayer bot) on the 1.21.4 test server.
# Starts the server, has TestBot join over a Docker network with no internet,
# then checks /debug state, forces an accident and shows the test event log.
#
# One-time setup (see README.md): build the image and create the network.
#   docker build -t ap-test-bot:4.39.0 tools/test-bot
#   docker network create --internal --subnet 10.250.77.0/29 ap-test-net
# The test server must run with ONLINE_MODE=FALSE and Debug.Test_Events: true.
# Never run this against a real server.
T="${AP_TEST_DIR:-$HOME/ap-compat-test}"; B="${AP_BOT_RUN:-$HOME/ap-dev/bot}"; C=ap-compat-1214
cd $T && docker compose up -d ap1214 2>&1 | tail -1
docker network connect ap-test-net $C 2>/dev/null || true
for i in $(seq 1 60); do docker logs --since 2m $C 2>&1 | grep -q 'Done (' && break; sleep 3; done
docker logs --since 2m $C 2>&1 | grep -E "online mode|offline|Done \(" | cut -c1-140 | head -4
mkdir -p $B/run; : > $B/run/cmd; : > $T/s1214/plugins/Accident-Prone/test-events.log
docker rm -f ap-test-bot >/dev/null 2>&1
docker run -d --name ap-test-bot --pull never --network ap-test-net --read-only --cap-drop ALL --security-opt no-new-privileges --memory 512m --pids-limit 128 -v $B/run:/ctl:ro ap-test-bot:4.39.0 >/dev/null
for i in $(seq 1 30); do docker logs ap-test-bot 2>&1 | grep -q '"spawn"\|"kicked"\|"error"' && break; sleep 2; done
echo "--- bot"; docker logs ap-test-bot 2>&1 | cut -c1-220 | head -12
r() { docker exec $C rcon-cli "$@" 2>&1 | sed 's/\x1b\[[0-9;]*m//g' | grep -v '^$' | cut -c1-160; }
echo "--- list"; r list
echo "--- debug state"; r debug state TestBot | head -8; echo "   lines: $(r debug state TestBot | wc -l)"
echo "--- force accident"; r debug bladder 100 TestBot; r pee TestBot; sleep 3
echo "--- bot saw"; docker logs ap-test-bot 2>&1 | tail -6 | cut -c1-220
echo "--- event log"; cat $T/s1214/plugins/Accident-Prone/test-events.log | tail -8
echo "--- plugin errors"; docker logs --since 3m $C 2>&1 | grep -E "ERROR|Exception|WARN" | grep -v "No key layers\|Advanced terminal" | cut -c1-200 | head -8
docker rm -f ap-test-bot >/dev/null 2>&1
