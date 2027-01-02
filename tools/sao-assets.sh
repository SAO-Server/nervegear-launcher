#!/usr/bin/env bash
# Copies optional local/untracked SAO screen assets (fonts, music, lyrics, and optional custom branding)
# into HMCL/src/main/resources/assets/sao-launcher without deleting committed tracked assets
# (glint/, offline/, logo.png, logo-light.png, wallpapers/wallpaper_01..03.jpg).
#
# Environment variables:
#   SAO_MOD_TREE                Path to the mod source tree (default: <repo>/../sao-neoforge120-serverlist)
#   SAO_FONT_DIR                Directory containing SAOUITT-Regular.ttf, SAOUITT-Bold.ttf, SAOWelcomeTT-Regular.ttf
#                               (default: <repo>/tools/sao-reference-assets/fonts)
#   SAO_PACKUI_JAR              Path to packui JAR containing title_crossing_field.ogg
#                               (default: $SAO_MOD_TREE/forge120-full/build/libs/sao_interface_packui-0.8-mppage2.jar)
#   SAO_WALLPAPER_DIR           Optional directory of wallpaper_??.jpg overrides
#   SAO_LOGO                    Optional dark-theme logo PNG override
#   SAO_LOGO_LIGHT              Optional light-theme logo PNG override
#   SAO_ALLOW_OVERWRITE_TRACKED Set to 1 to allow overwriting git-tracked files under assets/sao-launcher (default: 0)
set -euo pipefail
shopt -s nullglob

here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="$here/HMCL/src/main/resources/assets/sao-launcher"
mod="${SAO_MOD_TREE:-$here/../sao-neoforge120-serverlist}"
fonts="${SAO_FONT_DIR:-$here/tools/sao-reference-assets/fonts}"
jar="${SAO_PACKUI_JAR:-$mod/forge120-full/build/libs/sao_interface_packui-0.8-mppage2.jar}"
allow_overwrite_tracked="${SAO_ALLOW_OVERWRITE_TRACKED:-0}"

is_tracked() {
    local target="$1"
    local rel="${target#"$here"/}"
    git -C "$here" ls-files --error-unmatch -- "$rel" >/dev/null 2>&1
}

guard_target() {
    local target="$1"
    if [[ "$allow_overwrite_tracked" != "1" ]] && is_tracked "$target"; then
        echo "Refusing to overwrite git-tracked asset: ${target#"$here"/}" >&2
        echo "Set SAO_ALLOW_OVERWRITE_TRACKED=1 if you intentionally want to replace tracked files." >&2
        return 1
    fi
}

safe_copy() {
    local src="$1"
    local dst="$2"
    if [[ ! -f "$src" ]]; then
        echo "Missing source asset: $src" >&2
        return 1
    fi
    guard_target "$dst"
    cp "$src" "$dst"
}

resize_wallpaper() {
    local src="$1"
    local dst="$2"
    guard_target "$dst"
    if command -v sips >/dev/null 2>&1; then
        sips -Z 1920 "$src" --out "$dst" >/dev/null
    elif command -v magick >/dev/null 2>&1; then
        magick "$src" -resize "1920x1920>" "$dst"
    elif command -v convert >/dev/null 2>&1; then
        convert "$src" -resize "1920x1920>" "$dst"
    else
        cp "$src" "$dst"
    fi
}

# Preserve existing committed assets (glint/, offline/, wallpapers/, logo*.png); never rm -rf "$out".
mkdir -p "$out/fonts" "$out/wallpapers" "$out/music" "$out/lyrics"

if [[ ! -d "$fonts" ]]; then
    echo "Font directory not found: $fonts (set SAO_FONT_DIR)" >&2
    exit 1
fi
for font in SAOUITT-Regular.ttf SAOUITT-Bold.ttf SAOWelcomeTT-Regular.ttf; do
    safe_copy "$fonts/$font" "$out/fonts/$font"
done

if [[ -n "${SAO_WALLPAPER_DIR:-}" ]]; then
    if [[ ! -d "$SAO_WALLPAPER_DIR" ]]; then
        echo "Wallpaper directory not found: $SAO_WALLPAPER_DIR" >&2
        exit 1
    fi
    for f in "$SAO_WALLPAPER_DIR"/wallpaper_??.jpg; do
        resize_wallpaper "$f" "$out/wallpapers/$(basename "$f")"
    done
fi

if [[ -n "${SAO_LOGO:-}" ]]; then
    safe_copy "$SAO_LOGO" "$out/logo.png"
fi

if [[ -n "${SAO_LOGO_LIGHT:-}" ]]; then
    safe_copy "$SAO_LOGO_LIGHT" "$out/logo-light.png"
fi

lyrics_src="$mod/forge120-full/src/packui/resources/assets/sao/lyrics/title.lrc"
if [[ ! -f "$lyrics_src" ]]; then
    echo "Mod tree assets not found: $lyrics_src (set SAO_MOD_TREE)" >&2
    exit 1
fi
safe_copy "$lyrics_src" "$out/lyrics/title.lrc"

if [[ ! -f "$jar" ]]; then
    echo "PackUI JAR not found: $jar (set SAO_PACKUI_JAR)" >&2
    exit 1
fi
guard_target "$out/music/title.ogg"
unzip -p "$jar" assets/sao/sounds/entrance/title_crossing_field.ogg > "$out/music/title.ogg"

for k in intro loop outro; do
    safe_copy "$mod/forge120-full/src/packui/resources/assets/sao/sounds/entrance_helmet_$k.ogg" "$out/music/helmet_$k.ogg"
done

wallpaper_files=("$out/wallpapers"/*)
echo "wallpapers: ${#wallpaper_files[@]}"
du -sh "$out"
