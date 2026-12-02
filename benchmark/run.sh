#!/usr/bin/env bash
# The benchmark, in three stages, so the slow part (Docker builds + replay) runs once and the model
# can label the saved differences as often as needed:
#
#   benchmark/run.sh replay  [MR...]   build the baseline and each MR's image, replay the corpus, no model
#   benchmark/run.sh explain [MR...]   label the saved replays with the model in $LLM_MODEL (default llama3.2:3b)
#   benchmark/run.sh score             write results/benchmark-<model>.json and results/benchmark-baseline.json
#   benchmark/run.sh all               the three stages for every MR
#
# MR arguments are number prefixes, e.g. "benchmark/run.sh explain 07 08". Only change.patch and ticket.md
# are given to twin; expected.json is read by the scorer alone.
set -euo pipefail
cd "$(dirname "$0")/.."

RUNS=results/runs/benchmark
MODEL=${LLM_MODEL:-llama3.2:3b}
MODEL_DIR=${MODEL//[:\/]/_}

mr_dirs() {
  if (($#)); then
    for prefix in "$@"; do ls -d benchmark/mrs/"$prefix"-*/; done
  else
    ls -d benchmark/mrs/*/
  fi
}

# twin exits 1 when it finds a probable regression: for the benchmark that is a result, not a failure.
twin() { java -jar twin/target/twin.jar "$@" || [ $? -eq 1 ]; }

# Build an image of payment-service from the committed code, optionally with a patch applied.
build_image() {
  local tag=$1 patch=${2:-} src
  src=$(mktemp -d)
  git archive HEAD | tar -x -C "$src"
  if [ -n "$patch" ]; then (cd "$src" && git apply "$OLDPWD/$patch"); fi
  docker build -q -f "$src/payment-service/Dockerfile" -t "$tag" "$src" >/dev/null
  rm -rf "$src"
}

replay() {
  ./mvnw -B -q -pl twin -am package -Dmaven.test.skip=true -Dspotless.check.skip=true
  java -jar corpus/target/corpus.jar --seed 42 --count 1000 --out corpus/files
  echo "building the baseline image"
  build_image twin/payment-service:baseline
  for dir in $(mr_dirs "$@"); do
    local name out
    name=$(basename "$dir")
    out=$RUNS/$name
    mkdir -p "$out"
    echo "== $name: building the candidate image"
    build_image "twin/payment-service:$name" "$dir/change.patch"
    twin run --baseline twin/payment-service:baseline --candidate "twin/payment-service:$name" \
      --corpus corpus/files --out "$out/replay.json"
    docker rmi -f "twin/payment-service:$name" >/dev/null
  done
}

explain() {
  for dir in $(mr_dirs "$@"); do
    local name
    name=$(basename "$dir")
    echo "== $name: labelling with $MODEL"
    twin explain --report "$RUNS/$name/replay.json" --mr-diff "$dir/change.patch" --ticket "$dir/ticket.md" \
      --out "$RUNS/$name/$MODEL_DIR/report.json"
  done
}

score() {
  python3 benchmark/score.py --runs "$RUNS" --mrs benchmark/mrs --model "$MODEL" \
    --prompt "$(git log -1 --format=%h -- twin/src/main/java/dev/twin/explain/Prompt.java)"
}

case "${1:-}" in
  replay) shift; replay "$@" ;;
  explain) shift; explain "$@" ;;
  score) score ;;
  all) replay; explain; score ;;
  *) sed -n '2,13p' "$0"; exit 2 ;;
esac
