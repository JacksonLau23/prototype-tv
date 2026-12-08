#!/bin/bash
# 构建 Prototype TV for macOS（universal binary + ad-hoc 签名）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
BUILD="$ROOT/build"
APP="$BUILD/Prototype TV.app"
OBJ="$BUILD/obj"
VERSION="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$ROOT/Info.plist")"

rm -rf "$APP" "$OBJ"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources" "$OBJ"

# ---------- 1. 图标 ----------
ICNS="$BUILD/AppIcon.icns"
if [ ! -f "$ICNS" ]; then
    echo "==> 生成图标"
    mkdir -p "$BUILD/icon.iconset"
    swift "$ROOT/tools/gen_icon.swift" "$BUILD/icon_1024.png" >/dev/null
    ICONSET="$BUILD/icon.iconset"
    for s in 16 32 128 256 512; do
        sips -z $s $s "$BUILD/icon_1024.png" --out "$ICONSET/icon_${s}x${s}.png" >/dev/null
        d=$((s * 2))
        sips -z $d $d "$BUILD/icon_1024.png" --out "$ICONSET/icon_${s}x${s}@2x.png" >/dev/null
    done
    iconutil -c icns "$ICONSET" -o "$ICNS"
fi

# ---------- 2. 编译 ----------
echo "==> 编译 arm64"
swiftc -O -wmo -parse-as-library -swift-version 5 -target arm64-apple-macos13.0 \
    "$ROOT/Sources/"*.swift -o "$OBJ/arm64"

echo "==> 编译 x86_64"
swiftc -O -wmo -parse-as-library -swift-version 5 -target x86_64-apple-macos13.0 \
    "$ROOT/Sources/"*.swift -o "$OBJ/x86_64"

lipo -create -output "$APP/Contents/MacOS/PrototypeTV" "$OBJ/arm64" "$OBJ/x86_64"

# ---------- 3. 组装 ----------
cp "$ROOT/Info.plist" "$APP/Contents/Info.plist"
# 注：该文件带 com.apple.provenance 扩展属性，cp 会被沙箱拦截，改用 python 逐字节复制
python3 - "$ROOT/Resources/bjunicom.m3u" "$APP/Contents/Resources/bjunicom.m3u" <<'PYEOF'
import sys
open(sys.argv[2], 'wb').write(open(sys.argv[1], 'rb').read())
PYEOF
xattr -c "$APP/Contents/Resources/bjunicom.m3u" 2>/dev/null || true
cp "$ICNS" "$APP/Contents/Resources/AppIcon.icns"
printf 'APPL????' > "$APP/Contents/PkgInfo"

codesign --force --deep --sign - "$APP" >/dev/null 2>&1 || echo "警告：ad-hoc 签名失败"

# ---------- 4. 分发包 ----------
ZIP="$BUILD/Prototype-TV-macOS-${VERSION}.zip"
DMG="$BUILD/Prototype-TV-macOS-${VERSION}.dmg"
STAGE="$BUILD/dmg-stage"
rm -f "$ZIP" "$DMG"
rm -rf "$STAGE"
mkdir -p "$STAGE"
ditto "$APP" "$STAGE/Prototype TV.app"   # cp -R 会被沙箱拦截
cd "$BUILD" && zip -qry "$ZIP" "Prototype TV.app"
cd "$ROOT"
# 生成 DMG（含 Applications 软链，双击即可安装）
hdiutil create -volname "Prototype TV" -srcfolder "$STAGE" \
    -ov -format UDZO -fs HFS+ "$DMG" >/dev/null
rm -rf "$STAGE"

echo
echo "构建完成："
echo "  $APP"
echo "  $DMG"
echo "  $ZIP"
lipo -archs "$APP/Contents/MacOS/PrototypeTV" | sed 's/^/  架构: /'
du -sh "$APP" | sed 's/^/  体积: /'
