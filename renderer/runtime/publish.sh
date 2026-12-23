#!/usr/bin/env bash
# Publish the app that was built and tested from this commit. Run by .github/workflows/publish.yml.
set -euo pipefail
stop() { echo "::error::$1"; exit 1; }
# Public fingerprint of the signing key. Another key could not update an installed VoxyQuest.
signer=4ec164a589112788a99a1c1b94a7e9eba6fbedcf27fa09c5964e79237dde9e38
repo=$GITHUB_REPOSITORY tag="update-$NUMBER" title="VoxyQuest Update $NUMBER"
[[ "$NUMBER" =~ ^[0-9]{1,4}$ ]] || stop "The update number must be a whole number, such as 14."
[[ "$GITHUB_REF" == refs/heads/main ]] || stop "Choose the main branch. Only main can be published."
[[ -n "${VQ_KEYSTORE_B64:-}" && -n "${VQ_STORE_PASSWORD:-}" ]] ||
    stop "Add the secrets VQ_KEYSTORE_B64 and VQ_STORE_PASSWORD first: Settings > Secrets and variables > Actions."
taken=$(gh api "repos/$repo/releases?per_page=100" --jq '.[].tag_name')
if grep -qx "$tag" <<< "$taken"; then stop "Update $NUMBER is already published. Use the next number."; fi

# Only the exact commit that passed every test.
echo "Waiting for the tests of $GITHUB_SHA"
for ((i=0;i<${TRIES:-90};i++)); do
    read -r run state result < <(gh api "repos/$repo/actions/workflows/client.yml/runs?branch=main&head_sha=$GITHUB_SHA&per_page=1" \
        --jq '.workflow_runs[0]|[(.id//"none"),(.status//"none"),(.conclusion//"none")]|@tsv')
    [[ "$run" != none ]] || stop "This version was never tested. Run 'VoxyQuest Alpha' on main first."
    [[ "$state" != completed ]] || break
    sleep "${PAUSE:-20}"
done
[[ "$state" == completed ]] || stop "The tests are still running. Try again later."
[[ "$result" == success ]] || stop "The tests of this version did not pass ($result), so it was not published."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
gh run download "$run" --repo "$repo" --name VoxyQuest-Alpha --dir "$work"
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
export VQ_STORE_PASSWORD="$(printf %s "$VQ_STORE_PASSWORD" | tr -d '[:space:]')"
printf %s "$VQ_KEYSTORE_B64" | tr -d '[:space:]' | base64 -d > "$work/key" || stop "VQ_KEYSTORE_B64 is not complete. Paste the whole file."
"$tools/apksigner" sign --ks "$work/key" --ks-pass env:VQ_STORE_PASSWORD --out "$work/VoxyQuest.apk" "$work/VoxyQuest-Alpha.apk" ||
    stop "Signing failed. Check both secrets."
rm "$work/key"
"$tools/apksigner" verify --print-certs "$work/VoxyQuest.apk" | grep -q "SHA-256 digest: $signer" ||
    stop "The secrets hold a different key. This APK could not update an installed VoxyQuest."

printf '%s\n' "${NOTES:-}" "" 'Download `VoxyQuest.apk` below and install it on your Quest. It updates the version you have.' > "$work/notes.md"
gh release create "$tag" "$work/VoxyQuest.apk" --repo "$repo" --target "$GITHUB_SHA" --title "$title" --notes-file "$work/notes.md" --latest
sum=$(sha256sum "$work/VoxyQuest.apk" | cut -d' ' -f1)
gh api "repos/$repo/releases/tags/$tag" --jq '.assets[]|[.name,.digest]|@tsv' | grep -q "^VoxyQuest.apk[[:space:]]sha256:$sum$" ||
    stop "The release was made, but its APK does not match. Nothing old was deleted."
echo "Published $title"

# The code stays: this deletes release pages with their APKs, not tags.
if [[ "${REMOVE_OLD:-false}" == true ]]; then
    { grep -E '^v0\.1\.0-alpha\.[0-9]+$' <<< "$taken" || true; } | while read -r old; do
        gh release delete "$old" --repo "$repo" --yes < /dev/null
        echo "Deleted $old"
    done
fi
