#!/usr/bin/env bash
# Copie ce miroir vers un clone de F4EED/client_web_MT_bipper.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="${1:-}"
if [[ -z "${DEST}" || ! -d "${DEST}" ]]; then
  echo "Usage : $0 /chemin/vers/client_web_MT_bipper" >&2
  exit 1
fi
if [[ ! -f "${DEST}/pnpm-workspace.yaml" ]]; then
  echo "Le dossier n'a pas l'air d'un clone client_web_MT_bipper (pnpm-workspace.yaml manquant)." >&2
  exit 1
fi

while IFS= read -r -d '' src; do
  rel="${src#"${HERE}/"}"
  case "${rel}" in
    README.md|apply-to-web-client.sh) continue ;;
  esac
  mkdir -p "${DEST}/$(dirname "${rel}")"
  cp -a "${src}" "${DEST}/${rel}"
done < <(find "${HERE}" -type f -print0)

echo "Fichiers copiés vers ${DEST}"
echo "Vérifiez : git -C ${DEST} status"
