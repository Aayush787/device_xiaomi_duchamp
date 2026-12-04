#!/bin/bash

echo "Clonning Private keys"
croot && git clone https://github.com/ProjectInfinity-X/vendor_infinity-priv_keys-template vendor/infinity-priv/keys
cd vendor/infinity-priv/keys
./keys.sh
cd ../../..

echo "Unlock 4K 60FPS Cam Recording"
cd p*/a*/Aperture
git fetch https://github.com/Nothing-2A/android_packages_apps_Aperture.git
git cherry-pick 9509277efc852ad8bdcce204e0d9cfe104b6d190
cd ../../..

echo "Provide libbase-v34"
cd hardware/lineage/compat
git fetch https://github.com/mt6897-devs/hardware_lineage_compat.git
git cherry-pick e167e38df9e0e8623566b006dfdca0dcc908becf
cd ../../..

echo "Cloning Dolby"
git clone -b 16 https://github.com/Pong-Development/hardware_dolby.git hardware/dolby

MIUI_CAM="vendor/xiaomi/duchamp/proprietary/system_ext/priv-app/MiuiCamera/MiuiCamera.apk"
if [ ! -f "$MIUI_CAM" ] || [ "${MIUI_CAM}.part00" -nt "$MIUI_CAM" ]; then
    cat "${MIUI_CAM}".part* > "$MIUI_CAM"
fi

echo "Exporting prebuilt headers path"
export TARGET_PREBUILT_KERNEL_HEADERS=device/xiaomi/duchamp-kernel/kernel-uapi-headers.tar.gz

# Disable Reality Display Engine on Duchamp (MT6897).
(
    RED='\033[1;31m'
    GREEN='\033[1;32m'
    YELLOW='\033[1;33m'
    CYAN='\033[1;36m'
    RESET='\033[0m'

    TOP="$(gettop)"
    PATCH="$TOP/device/xiaomi/duchamp/patches/disable-reality-engine.patch"

    printf "\n${CYAN}============================================${RESET}\n"
    printf "${CYAN}  Duchamp | Reality Display Engine Patcher${RESET}\n"
    printf "${CYAN}============================================${RESET}\n"

    if [ -z "$TOP" ] || [ ! -f "$TOP/build/envsetup.sh" ]; then
        printf "${RED}[ERROR] Android source root not found!${RESET}\n"
        exit 1
    fi

    if [ ! -f "$PATCH" ]; then
        printf "${RED}[ERROR] Reality Engine patch not found!${RESET}\n"
        exit 1
    fi

    cd "$TOP" || exit 1

    if patch -p1 -R --dry-run --force --fuzz=0 < "$PATCH" >/dev/null 2>&1; then

        printf "${YELLOW}[SKIPPED] Patch already applied!${RESET}\n"

    elif patch -p1 --dry-run --force --fuzz=0 < "$PATCH" >/dev/null 2>&1; then

        printf "${CYAN}[INFO] Applying Reality Engine patch...${RESET}\n"

        if patch -p1 --force --fuzz=0 < "$PATCH"; then
            printf "${GREEN}[SUCCESS] Patch applied successfully!${RESET}\n"
            printf "${GREEN}[SUCCESS] Reality Engine disabled for Duchamp.${RESET}\n"
        else
            printf "${RED}[FAILED] Patch application failed!${RESET}\n"
            exit 1
        fi

    else
        printf "${RED}[ERROR] Patch conflict or partially applied!${RESET}\n"
        printf "${RED}[ERROR] Please check your ROM source.${RESET}\n"
        exit 1
    fi

    printf "${CYAN}============================================${RESET}\n\n"
)
