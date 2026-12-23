#!/usr/bin/env bash
# Checks that the mod version, the newest changelog section and the tag (if given) agree.
# Prints the version, and writes the notes of the release to the given file.
# Usage: check-release.sh <notes file> [tag]
set -euo pipefail

notes_file=$1
tag=${2-}

version=$(tr -d '\r' < gradle.properties | sed -n 's/^mod_version=//p')
if [[ ! $version =~ ^[0-9A-Za-z][0-9A-Za-z.+-]*$ ]]; then
    echo "::error::gradle.properties has no usable mod_version: '$version'" >&2
    exit 1
fi

newest=$(tr -d '\r' < CHANGELOG.md | awk '/^## / && !found { found = 1; print substr($0, 4) }')
if [[ $newest != "$version" ]]; then
    echo "::error::mod_version is $version, but the newest section of CHANGELOG.md is for '$newest'" >&2
    exit 1
fi

if [[ -n $tag && $tag != "v$version" ]]; then
    echo "::error::The tag is $tag, but mod_version is $version, so the tag should be v$version" >&2
    exit 1
fi

tr -d '\r' < CHANGELOG.md | awk '/^## / { sections++; next } sections == 1' > "$notes_file"
echo "$version"
