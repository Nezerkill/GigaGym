#!/usr/bin/env bash
# Запускает Playwright MCP с Chromium из кэша Playwright.
# На NixOS у бинарника Chromium нет системных библиотек в стандартном пути,
# поэтому они поднимаются через nix-shell, а LD_LIBRARY_PATH собирается из
# NIX_LDFLAGS. Аргументы MCP можно дополнить своими.
set -euo pipefail

PACKAGES=(
    nspr nss glib gtk3 libgbm libdrm alsa-lib pango cairo expat dbus cups
    libxkbcommon systemd libx11 libxcomposite libxdamage libxext libxfixes
    libxrandr libxrender libxtst libxi libxcursor libxscrnsaver
)

exec nix-shell -p "${PACKAGES[@]}" --run '
    export LD_LIBRARY_PATH=$(for f in $NIX_LDFLAGS; do
        case $f in -L*) echo ${f#-L};; esac
    done | paste -sd:)
    exec npx -y @playwright/mcp@0.0.86 --headless --isolated --no-sandbox --browser chromium "$@"
' -- "$@"
