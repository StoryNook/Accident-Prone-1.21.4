#!/bin/bash
# usage: tools/gen-scenarios.sh [repo dir] [out dir]
# Writes scenarios.jsonl (one request body per scenario, model = "MODEL") into the out dir, by running only
# ScenarioRequestsTest in the same kind of offline container the test script uses, with the out dir mounted
# read-write. Defaults: repo = the folder above this script, out = ~/ap-dev/model-compare.
# Then: tools/model_compare.py --requests <out>/scenarios.jsonl --models m1,m2 --out <dir>
D=$(realpath "${1:-$(dirname "$0")/..}")
O=$(realpath -m "${2:-$HOME/ap-dev/model-compare}")
mkdir -p "$O"
docker image inspect maven:3.9-eclipse-temurin-21 >/dev/null 2>&1 || docker load -q -i ~/ap-dev/images/maven-3.9-eclipse-temurin-21.tar >/dev/null
docker run --rm --pull never --network none --memory 4g --tmpfs /tmp:exec,size=2g -u $(id -u):$(id -g) \
  -v ~/.m2/repository:/m2:ro -v "$D":/w:ro -v "$O":/out maven:3.9-eclipse-temurin-21 bash -c \
  'cp -a /w/. /tmp/b && cd /tmp/b && rm -rf target && mvn -o -B -q test -Dtest=ScenarioRequestsTest -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.repo.local=/m2 -Dmaven.antrun.skip=true -Dscenarios.out=/out/scenarios.jsonl 2>&1 | grep -v -E "SLF4J|copy_reference|cannot create directory" | tail -40; r=${PIPESTATUS[0]}; [ $r = 0 ] && echo DONE || echo FAILED'
echo "lines: $(wc -l < "$O/scenarios.jsonl")  file: $O/scenarios.jsonl"
