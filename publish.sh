#!/usr/bin/env bash
# Publish the Android project. Authentication is handled by Git's credential helper.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
repo='https://github.com/haider-9/kivo.git'
usage() { printf 'Usage: ./publish.sh [--dry-run] ["commit message"]\n'; }
fail() { printf 'Kivo: %s\n' "$*" >&2; exit 1; }

preview=false
case "${1:-}" in
    --dry-run) preview=true; shift ;;
    -h|--help) usage; exit 0 ;;
    -*) usage >&2; exit 2 ;;
esac
(( $# <= 1 )) || { usage >&2; exit 2; }
[[ -f app/build.gradle.kts && -f settings.gradle.kts && -f README.md ]] ||
    fail "Run the script from a complete Kivo checkout."

# Avoid picking up a parent repository when running from an extracted source ZIP.
if [[ "$preview" == true ]]; then
    scratch=$(mktemp -d)
    trap 'rm -rf -- "$scratch"' EXIT
    export GIT_INDEX_FILE="$scratch/index"
    if [[ ! -e .git ]]; then
        git init -q -b main --bare "$scratch/git"
        export GIT_DIR="$scratch/git" GIT_WORK_TREE="$PWD"
    else
        # Use the actual checkout's index without modifying its staged changes.
        index=$(env -u GIT_INDEX_FILE git rev-parse --git-path index)
        if [[ -f "$index" ]]; then cp -- "$index" "$GIT_INDEX_FILE"; fi
    fi
elif [[ ! -e .git ]]; then
    git init -b main
fi

branch=$(git symbolic-ref --quiet --short HEAD) || fail "Check out main before publishing."
[[ "$branch" == main ]] || fail "Current branch is $branch. Switch to main before publishing."
if git remote | grep -Fxq origin; then
    [[ "$(git remote get-url --all origin)" == "$repo" &&
       "$(git remote get-url --push --all origin)" == "$repo" ]] ||
        fail "origin points elsewhere. Check git remote -v before publishing."
elif [[ "$preview" == false ]]; then
    git remote add origin "$repo"
fi

git add -A -- .gitignore README.md publish.sh gradle gradlew gradlew.bat \
    gradle.properties settings.gradle.kts build.gradle.kts app branding
while IFS= read -r -d '' file; do
    case "/$file" in
        */.env|*/.env.*|*/local.properties|*/key.properties|*/signing.properties|*/secrets.properties|*/google-services.json|*/.gradle/*|*/build/*|*.keystore|*.jks|*.pem|*.p12|*.key|*.apk|*.aab|*.setbook|*.db|*.sqlite*)
            fail "Refusing to publish private or generated file: $file" ;;
    esac
    case "$file" in
        .gitignore|README.md|publish.sh|gradle/*|gradlew|gradlew.bat|gradle.properties|settings.gradle.kts|build.gradle.kts|app/*|branding/*) ;;
        *) fail "Unexpected staged file: $file. Review your index before publishing." ;;
    esac
done < <(git diff --cached --name-only --diff-filter=ACMRT -z)

git diff --cached --check
if git rev-parse --verify HEAD >/dev/null 2>&1; then
    message=${1:-"Update Kivo"}
else
    message=${1:-"first commit"}
fi
if [[ "$preview" == true ]]; then
    git diff --cached --stat
    printf 'Preview only. Destination: %s (main)\n' "$repo"
    exit 0
fi
if ! git diff --cached --quiet; then
    git commit -m "$message"
else
    printf 'No changes to commit. Retrying any pending push.\n'
fi
git push --set-upstream origin main
