#!/usr/bin/env bash
# Makes the key that signs Begoo, and hands it to GitHub if the gh command is signed in.
#
#   scripts/setup-signing.sh
#
# The key is ~/android-keys/androidDev.begoo.jks, or the file BEGOO_KEYSTORE names. If it exists, it is
# used as it is. The password is asked for, and is never shown, written to disk or put on a command line.
# Keep a copy of both somewhere safe: without this key, nobody can ever update an installed Begoo.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
umask 077

keystore="${BEGOO_KEYSTORE:-$HOME/android-keys/androidDev.begoo.jks}"
alias=begoo

# ask TEXT [repeat]: prints the password typed into a pinentry dialog, or at the terminal without one.
ask() {
  local text="$1" repeat="${2:-}" answer again
  if command -v pinentry >/dev/null && [[ -n "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ]]; then
    answer="$({
      echo "SETTITLE Begoo signing key"
      echo "SETDESC $text"
      echo "SETPROMPT Password:"
      [[ -z "$repeat" ]] || printf 'SETREPEAT Again:\nSETREPEATERROR The passwords differ\n'
      echo GETPIN
      echo BYE
    } | pinentry | sed -n 's/^D //p')"
    # The protocol escapes these three characters.
    answer="${answer//%0A/$'\n'}"
    answer="${answer//%0D/$'\r'}"
    answer="${answer//%25/%}"
  else
    read -rsp "$text: " answer </dev/tty
    echo >/dev/tty
    if [[ -n "$repeat" ]]; then
      read -rsp "Again: " again </dev/tty
      echo >/dev/tty
      [[ "$answer" == "$again" ]] || { echo "The passwords differ." >&2; return 1; }
    fi
  fi
  [[ -n "$answer" ]] || { echo "No password was given." >&2; return 1; }
  printf '%s' "$answer"
}

if [[ -e "$keystore" ]]; then
  password="$(ask "Password of $keystore")"
  PASSWORD="$password" keytool -list -keystore "$keystore" -alias "$alias" -storepass:env PASSWORD >/dev/null 2>&1 ||
    { echo "The password is wrong, or $keystore has no key called $alias." >&2; exit 1; }
  echo "Using $keystore."
else
  password="$(ask "Choose a password for the new key (at least 6 characters)" repeat)"
  if [[ ${#password} -lt 6 || "$password" == *[!\ -~]* ]]; then
    echo "The password needs at least 6 characters: English letters, digits and symbols." >&2
    exit 1
  fi
  mkdir -p "$(dirname "$keystore")"
  PASSWORD="$password" keytool -genkeypair -keystore "$keystore" -storetype PKCS12 \
    -alias "$alias" -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 36500 \
    -storepass:env PASSWORD -keypass:env PASSWORD -dname "CN=Begoo" 2>/dev/null
  echo "Made $keystore. Back it up, and its password."
fi

if command -v gh >/dev/null && gh repo view >/dev/null 2>&1; then
  base64 < "$keystore" | tr -d '\n' | gh secret set SIGNING_KEYSTORE_BASE64
  printf '%s' "$password" | gh secret set SIGNING_STORE_PASSWORD
  printf '%s' "$alias" | gh secret set SIGNING_KEY_ALIAS
  printf '%s' "$password" | gh secret set SIGNING_KEY_PASSWORD
  echo "The repository's secrets are set."
else
  echo "To let GitHub sign releases, run this again once gh is signed in and the project has a GitHub remote,"
  echo "or add the four secrets by hand as docs/RELEASING.md describes."
fi
