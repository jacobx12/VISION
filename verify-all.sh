#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sha256sum --quiet -c DEPENDENCIES.sha256
bash build.sh
bash checks/run.sh
bash checks/http.sh
bash checks/pool.sh
python3 checks/messages.py
