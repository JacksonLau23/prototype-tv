#!/bin/bash
# 构建 Prototype TV for macOS（universal binary + ad-hoc 签名）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
BUILD="$ROOT/build"
APP="$BUILD/Prototype TV.app"
OBJ="$BUILD/obj"
VERSION="1.32"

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
sed -i '' "s|<string>1.32</string>|<string>${VERSION}</string>|" "$APP/Contents/Info.plist" 2>/dev/null || true
cp "$ROOT/Resources/bjunicom.m3u" "$APP/Contents/Resources/bjunicom.m3u"
cp "$ICNS" "$APP/Contents/Resources/AppIcon.icns"
printf 'APPL????' > "$APP/Contents/PkgInfo"

codesign --force --deep --sign - "$APP" >/dev/null 2>&1 || echo "警告：ad-hoc 签名失败"

# ---------- 4. 分发包 ----------
ZIP="$BUILD/Prototype-TV-macOS-${VERSION}.zip"
rm -f "$ZIP"
cd "$BUILD" && zip -qry "$ZIP" "Prototype TV.app"
cd "$ROOT"

echo
echo "构建完成："
echo "  $APP"
echo "  $ZIP"
lipo -archs "$APP/Contents/MacOS/PrototypeTV" | sed 's/^/  架构: /'
du -sh "$APP" | sed 's/^/  体积: /'
