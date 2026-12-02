"""Validates .gitlab-ci.yml against the JSON schema GitLab's own pipeline editor uses.

    python3 scripts/lint-gitlab-ci.py [.gitlab-ci.yml]

Needs PyYAML and jsonschema. The schema is downloaded once into ~/.cache/twin/.
It checks structure and keywords, not that the jobs run: that needs a GitLab runner.
"""
import json
import sys
import urllib.request
from pathlib import Path

import jsonschema
import yaml

SCHEMA_URL = "https://gitlab.com/gitlab-org/gitlab/-/raw/master/app/assets/javascripts/editor/schema/ci.json"
CACHE = Path.home() / ".cache" / "twin" / "gitlab-ci-schema.json"


def main():
    if not CACHE.exists():
        CACHE.parent.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(SCHEMA_URL, timeout=30) as response:
            CACHE.write_bytes(response.read())
    schema = json.loads(CACHE.read_text())
    path = sys.argv[1] if len(sys.argv) > 1 else ".gitlab-ci.yml"
    errors = list(jsonschema.Draft7Validator(schema).iter_errors(yaml.safe_load(Path(path).read_text())))
    for error in errors:
        print(f"{path}: {'/'.join(map(str, error.absolute_path)) or '(root)'}: {error.message[:300]}")
    print(f"{path}: {'valid' if not errors else f'{len(errors)} errors'}")
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
