#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -d data/tools ]]; then
  for home in "$PWD"/data/tools/zulu*/zulu*/Contents/Home; do
    if [[ -x "$home/bin/java" ]]; then export JAVA_HOME="$home"; fi
  done
  for bin in "$PWD"/data/tools/apache-maven-*/bin; do
    if [[ -x "$bin/mvn" ]]; then export PATH="$bin:$PATH"; fi
  done
fi
mvn package
(cd web && npm ci && npm run build)
uv venv --allow-existing --python 3.12
uv pip install -r services/demo/requirements.txt
mkdir -p data/bge
for item in tokenizer.json onnx/model_quantized.onnx; do
  out="data/bge/${item##*/}"
  if [[ ! -s "$out" ]]; then
    curl --fail --location --retry 2 "https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/main/$item" -o "$out.part"
    mv "$out.part" "$out"
  fi
done
