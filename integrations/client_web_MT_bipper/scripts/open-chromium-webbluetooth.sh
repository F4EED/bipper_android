#!/usr/bin/env bash
# Ouvre GerMaCrise dans Chrome / Chromium / Edge avec Web Bluetooth.
#
# Sous Linux, Chromium et Chrome masquent navigator.bluetooth tant que les
# fonctionnalités expérimentales ne sont pas activées. Si Chromium tourne déjà
# SANS ces flags, un second lancement ne fait qu'ouvrir un onglet dans le
# processus existant — d'où un profil dédié (--user-data-dir).
#
# Snap : tente `snap connect chromium:bluez` (BlueZ sinon bloqué).
#
# Usage : bash scripts/open-chromium-webbluetooth.sh [URL]
set -euo pipefail

URL="${1:-http://localhost:5173}"
PROFILE="${XDG_CONFIG_HOME:-$HOME/.config}/germa-crise-browser"

FLAGS=(
  --user-data-dir="${PROFILE}"
  --no-first-run
  --no-default-browser-check
  --enable-experimental-web-platform-features
  --enable-features=WebBluetooth
  --enable-blink-features=WebBluetooth
)

is_snap_wrapper() {
  local bin_path
  bin_path="$(command -v "$1" 2>/dev/null || true)"
  [[ -n "${bin_path}" ]] || return 1
  [[ "${bin_path}" == /snap/* ]] && return 0
  if [[ -L "${bin_path}" ]]; then
    local target
    target="$(readlink -f "${bin_path}" 2>/dev/null || true)"
    [[ "${target}" == /snap/* ]] && return 0
  fi
  return 1
}

snap_name_for() {
  local bin="$1"
  local bin_path target
  bin_path="$(command -v "${bin}" 2>/dev/null || true)"
  [[ -n "${bin_path}" ]] || return 1
  target="$(readlink -f "${bin_path}" 2>/dev/null || echo "${bin_path}")"
  if [[ "${target}" == /snap/* ]]; then
    # /snap/chromium/current/usr/lib/chromium-browser/chrome → chromium
    local part
    part="$(echo "${target}" | awk -F/ '{print $3}')"
    echo "${part}"
    return 0
  fi
  case "${bin}" in
    chromium|chromium-browser) echo "chromium" ;;
    google-chrome|google-chrome-stable) echo "chromium" ;;
    *) return 1 ;;
  esac
}

ensure_snap_bluez() {
  local bin="$1"
  command -v snap >/dev/null 2>&1 || return 0
  is_snap_wrapper "${bin}" || return 0
  local name
  name="$(snap_name_for "${bin}" 2>/dev/null || echo chromium)"
  snap connect "${name}:bluez" 2>/dev/null || true
  snap connect "${name}:bluetooth-control" 2>/dev/null || true
}

try_open() {
  local bin="$1"
  command -v "${bin}" >/dev/null 2>&1 || return 1
  ensure_snap_bluez "${bin}"
  mkdir -p "${PROFILE}"
  nohup "${bin}" "${FLAGS[@]}" "${URL}" >/dev/null 2>&1 &
  echo "Navigateur : ${bin} (profil GerMaCrise + Web Bluetooth) → ${URL}"
  return 0
}

try_flatpak() {
  command -v flatpak >/dev/null 2>&1 || return 1
  local app
  for app in org.chromium.Chromium com.google.Chrome com.microsoft.Edge \
    com.brave.Browser com.github.Eloston.UngoogledChromium; do
    if flatpak info "${app}" >/dev/null 2>&1; then
      mkdir -p "${PROFILE}"
      nohup flatpak run "${app}" "${FLAGS[@]}" "${URL}" >/dev/null 2>&1 &
      echo "Navigateur : flatpak ${app} (profil GerMaCrise + Web Bluetooth) → ${URL}"
      return 0
    fi
  done
  return 1
}

# Si le navigateur par défaut est déjà Chromium/Chrome/Edge/Brave, on le garde.
default_desktop="$(xdg-settings get default-web-browser 2>/dev/null || true)"
case "${default_desktop}" in
  *chromium*)
    if try_open chromium; then exit 0; fi
    if try_open chromium-browser; then exit 0; fi
    ;;
  *google-chrome*)
    if try_open google-chrome; then exit 0; fi
    if try_open google-chrome-stable; then exit 0; fi
    ;;
  *microsoft-edge*)
    if try_open microsoft-edge; then exit 0; fi
    if try_open microsoft-edge-stable; then exit 0; fi
    ;;
  *brave*)
    if try_open brave-browser; then exit 0; fi
    if try_open brave; then exit 0; fi
    ;;
esac

# Chromium d'abord (apt, snap, ungoogled), puis Chrome / Edge / Brave.
if try_open chromium; then exit 0; fi
if try_open chromium-browser; then exit 0; fi
if try_open google-chrome-stable; then exit 0; fi
if try_open google-chrome; then exit 0; fi
if try_open microsoft-edge-stable; then exit 0; fi
if try_open microsoft-edge; then exit 0; fi
if try_open brave-browser; then exit 0; fi
if try_open brave; then exit 0; fi
if try_flatpak; then exit 0; fi

if command -v xdg-open >/dev/null 2>&1; then
  echo "Aucun Chromium/Chrome/Edge trouvé. xdg-open (souvent Firefox) : pas de Web Bluetooth."
  echo "Installez Chromium ou Google Chrome, ou utilisez l'onglet Serial (USB)."
  xdg-open "${URL}" >/dev/null 2>&1 &
  exit 0
fi

echo "Impossible d'ouvrir un navigateur. Allez sur ${URL} avec Chromium ou Chrome."
exit 1
