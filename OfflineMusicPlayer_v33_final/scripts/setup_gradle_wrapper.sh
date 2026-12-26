#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

GRADLE_VERSION="8.11.1"
WRAPPER_DIR="${PROJECT_ROOT}/gradle/wrapper"
WRAPPER_JAR="${WRAPPER_DIR}/gradle-wrapper.jar"
WRAPPER_TMP="${WRAPPER_JAR}.tmp.$$"
WRAPPER_URL="https://raw.githubusercontent.com/gradle/gradle/v${GRADLE_VERSION}/gradle/wrapper/gradle-wrapper.jar"
# Official Gradle 8.11.1 wrapper JAR SHA-256 (https://gradle.org/release-checksums/)
EXPECTED_SHA256="2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046"

cleanup() {
    rm -f "${WRAPPER_TMP}"
}
trap cleanup EXIT

compute_sha256() {
    local target_file="$1"
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "${target_file}" | awk '{print tolower($1)}'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "${target_file}" | awk '{print tolower($1)}'
    elif command -v openssl >/dev/null 2>&1; then
        openssl dgst -sha256 "${target_file}" | awk '{print tolower($NF)}'
    else
        echo "ERROR: No SHA-256 verification tool found (requires sha256sum, shasum, or openssl)." >&2
        return 1
    fi
}

mkdir -p "${WRAPPER_DIR}"

if [ -f "${PROJECT_ROOT}/gradlew" ]; then
    chmod +x "${PROJECT_ROOT}/gradlew"
fi

if [ -f "${WRAPPER_JAR}" ]; then
    ACTUAL_EXISTING="$(compute_sha256 "${WRAPPER_JAR}")"
    if [ "${ACTUAL_EXISTING}" = "${EXPECTED_SHA256}" ]; then
        echo "Gradle ${GRADLE_VERSION} wrapper JAR already present and SHA-256 verified."
        exit 0
    fi
    echo "Existing gradle-wrapper.jar checksum mismatch (got ${ACTUAL_EXISTING}); re-downloading verified Gradle ${GRADLE_VERSION} wrapper JAR..." >&2
    rm -f "${WRAPPER_JAR}"
fi

echo "Downloading Gradle ${GRADLE_VERSION} wrapper JAR from ${WRAPPER_URL}..."
if command -v curl >/dev/null 2>&1; then
    if ! curl --fail --silent --show-error --location --connect-timeout 15 --max-time 60 -o "${WRAPPER_TMP}" "${WRAPPER_URL}"; then
        echo "ERROR: Failed to download Gradle ${GRADLE_VERSION} wrapper JAR via curl from ${WRAPPER_URL}." >&2
        exit 1
    fi
elif command -v wget >/dev/null 2>&1; then
    if ! wget -q --timeout=15 --tries=2 -O "${WRAPPER_TMP}" "${WRAPPER_URL}"; then
        echo "ERROR: Failed to download Gradle ${GRADLE_VERSION} wrapper JAR via wget from ${WRAPPER_URL}." >&2
        exit 1
    fi
else
    echo "ERROR: Neither curl nor wget is installed; cannot download gradle-wrapper.jar." >&2
    exit 1
fi

if [ ! -s "${WRAPPER_TMP}" ]; then
    echo "ERROR: Downloaded Gradle wrapper JAR is empty." >&2
    exit 1
fi

ACTUAL_SHA256="$(compute_sha256 "${WRAPPER_TMP}")"
if [ "${ACTUAL_SHA256}" != "${EXPECTED_SHA256}" ]; then
    echo "ERROR: SHA-256 verification failed for Gradle ${GRADLE_VERSION} wrapper JAR!" >&2
    echo "  Expected: ${EXPECTED_SHA256}" >&2
    echo "  Actual:   ${ACTUAL_SHA256}" >&2
    echo "Refusing to install unverified wrapper JAR." >&2
    exit 1
fi

mv -f "${WRAPPER_TMP}" "${WRAPPER_JAR}"
echo "Verified Gradle ${GRADLE_VERSION} wrapper JAR (SHA-256: ${ACTUAL_SHA256})."
echo "Installed: ${WRAPPER_JAR}"
