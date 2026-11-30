#!/usr/bin/env -S PYTHONPATH=../../../tools/extract-utils python3
#
# SPDX-FileCopyrightText: 2024 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

import os
from unittest.mock import patch

from extract_utils.fixups_blob import (
    blob_fixup,
    blob_fixups_user_type,
)
from extract_utils.fixups_lib import (
    lib_fixups,
    lib_fixups_user_type,
)
from extract_utils.main import (
    ExtractUtils,
    ExtractUtilsModule,
)
from extract_utils.utils import run_cmd

namespace_imports = [
    'device/xiaomi/duchamp',
    'hardware/mediatek',
    'hardware/mediatek/libion_mtk',
    'hardware/mediatek/libmtkperf_client',
    'hardware/xiaomi',
]

def lib_fixup_vendor_suffix(lib: str, partition: str, *args, **kwargs):
    return f'{lib}-{partition}' if partition == 'vendor' else None


lib_fixups: lib_fixups_user_type = {
    **lib_fixups,
    ('libtflite_mtk',
     'vendor.mediatek.hardware.apuware.utils-V1-ndk',
     'vendor.mediatek.hardware.apuware.utils@2.0',
     'vendor.mediatek.hardware.camera.isphal-V1-ndk',
     'vendor.mediatek.hardware.videotelephony-V1-ndk'): lib_fixup_vendor_suffix,
}

_displayservice_ping = (
    b'_ZN7lineage10frameworks14displayservice4V1_014IEventCallback4pingEv'
)
_displayservice_unresolved = (
    rb'_ZN7lineage10frameworks14displayservice4V1_01[45]I[A-Za-z0-9_]*'
    rb'(?:linkToDeath|unlinkToDeath|getDebugInfo|getHashChain|'
    rb'interfaceChain|interfaceDescriptor|5debug|registerForNotifications)'
    rb'[A-Za-z0-9_]*'
)
_displayservice_ctor_vtable = (
    rb'_ZTCN[A-Za-z0-9_]+E\d+_'
    rb'N7lineage10frameworks14displayservice4V1_01[45]I[A-Za-z0-9_]*E'
)

def miuicamera_patch(ctx, file, file_path, *args, **kwargs):
    count = int(os.environ.get('GIT_CONFIG_COUNT', '0'))

    with patch.dict(os.environ, {
        'GIT_CONFIG_COUNT': str(count + 1),
        f'GIT_CONFIG_KEY_{count}': 'core.quotePath',
        f'GIT_CONFIG_VALUE_{count}': 'false',
    }):
        blob_fixup().apktool_patch('blob-patches/MIUICamera/').run(
            ctx, file, file_path)


blob_fixups: blob_fixups_user_type = {
    'vendor/lib64/hw/audio.primary.mediatek.so': blob_fixup()
        .replace_needed('libalsautils.so', 'libalsautils-v34.so')
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v34.so')
        .replace_needed('vendor.mediatek.hardware.bluetooth.audio-V1-ndk.so', 'vendor.mediatek.hardware.bluetooth.audio-V2-ndk.so')
        .binary_regex_replace(b'A2dpsuspendonly', b'A2dpSuspended\x00\x00')
        .binary_regex_replace(b'BTAudiosuspend', b'A2dpSuspended\x00'),

    'vendor/lib64/hw/android.hardware.audio@7.1-impl-mediatek.so': blob_fixup()
        .replace_needed('android.hardware.audio@7.1-util.so', 'android.hardware.audio@7.1-util-v34.so'),

    ('vendor/lib64/android.hardware.bluetooth.audio-impl-mediatek.so',
     'vendor/lib64/libbluetooth_audio_session_aidl_mtk.so'): blob_fixup()
        .replace_needed('vendor.mediatek.hardware.bluetooth.audio-V1-ndk.so', 'vendor.mediatek.hardware.bluetooth.audio-V2-ndk.so'),

    'vendor/lib64/hw/android.hardware.soundtrigger3-impl.so': blob_fixup()
        .replace_needed('libaudio_aidl_conversion_common_ndk.so', 'libaudio_aidl_conversion_common_ndk-v34.so'),

    'vendor/lib64/hw/audio.bluetooth.mediatek.so': blob_fixup()
        .replace_needed('libbluetooth_audio_session.so', 'libbluetooth_audio_session-v34.so')
        .binary_regex_replace(b'BTAudiosuspend', b'A2dpSuspended\x00'),

    'vendor/lib64/libbluetooth_audio_session-v34.so': blob_fixup()
        .replace_needed('libbluetooth_audio_session_aidl.so', 'libbluetooth_audio_session_aidl-v34.so'),

    'vendor/lib64/android.hardware.bluetooth.audio-impl-mediatek.so': blob_fixup()
        .add_needed('libbluetooth_audio_session_aidl_mtk_shim.so'),

    ('vendor/etc/init/hw/init.batterysecret.rc',
     'vendor/etc/init/hw/init.mi_thermald.rc'): blob_fixup()
        .regex_replace('.*seclabel.*\n', ''),

    ('vendor/lib64/libarmnn_ndk.mtk.vndk.so',
     'vendor/lib64/mt6897/lib3a.ae.stat.so'): blob_fixup()
        .add_needed('liblog.so'),

    'vendor/lib64/mt6897/libmtkcam_hal_android_app_cbadaptor.so': blob_fixup()
        .replace_needed('android.frameworks.displayservice@1.0.so', 'lineage.frameworks.displayservice@1.0.so')
        .binary_regex_replace(b'7android10frameworks14displayservice', b'7lineage10frameworks14displayservice')
        .binary_regex_replace(_displayservice_unresolved, lambda m: _displayservice_ping.ljust(len(m.group(0)), b'\x00'))
        .binary_regex_replace(_displayservice_ctor_vtable, lambda m: _displayservice_ping.ljust(len(m.group(0)), b'\x00')),

    'vendor/lib64/mt6897/libmtkcam_hal_aidl_common.so': blob_fixup()
        .replace_needed('android.hardware.camera.common-V2-ndk.so', 'android.hardware.camera.common-V1-ndk.so'),

    ('vendor/lib64/mt6897/libmtkcam_grallocutils.so',
     'vendor/lib64/libmtkcam_grallocutils_aidlv1helper.so'): blob_fixup()
        .replace_needed('android.hardware.graphics.allocator-V1-ndk.so', 'android.hardware.graphics.allocator-V2-ndk.so')
        .replace_needed('android.hardware.graphics.common-V4-ndk.so', 'android.hardware.graphics.common-V7-ndk.so'),

    ('odm/lib64/libTrueSight.so',
     'odm/lib64/libalLDC.so',
     'odm/lib64/libalAILDC.so',
     'odm/lib64/libalhLDC.so',
     'vendor/lib64/libMiPhotoFilter.so',
     'vendor/lib64/mt6897/libneuralnetworks_sl_driver_mtk_prebuilt.so'): blob_fixup()
        .clear_symbol_version('AHardwareBuffer_allocate')
        .clear_symbol_version('AHardwareBuffer_createFromHandle')
        .clear_symbol_version('AHardwareBuffer_describe')
        .clear_symbol_version('AHardwareBuffer_getNativeHandle')
        .clear_symbol_version('AHardwareBuffer_isSupported')
        .clear_symbol_version('AHardwareBuffer_lock')
        .clear_symbol_version('AHardwareBuffer_lockPlanes')
        .clear_symbol_version('AHardwareBuffer_release')
        .clear_symbol_version('AHardwareBuffer_unlock'),

    'vendor/lib64/mt6897/libmtkcam_hwnode.jpegnode.so': blob_fixup()
        .replace_needed('libultrahdr.so', 'libultrahdr-v34.so'),

    'vendor/lib64/libultrahdr-v34.so': blob_fixup()
        .replace_needed('libjpegencoder.so', 'libjpegencoder-v34.so')
        .replace_needed('libjpegdecoder.so', 'libjpegdecoder-v34.so'),

    ('vendor/bin/hw/mt6897/android.hardware.graphics.allocator-V2-service-mediatek.mt6897',
     'vendor/lib64/egl/mt6897/libGLES_mali.so',
     'vendor/lib64/hw/mt6897/android.hardware.graphics.allocator-V2-mediatek.so',
     'vendor/lib64/hw/mt6897/android.hardware.graphics.mapper@4.0-impl-mediatek.so',
     'vendor/lib64/hw/mt6897/mapper.mediatek.so',
     'vendor/lib64/libaimemc.so',
     'vendor/lib64/vendor.mediatek.hardware.camera.isphal-V1-ndk.so',
     'vendor/lib64/vendor.mediatek.hardware.pq_aidl-V2-ndk.so',
     'vendor/lib64/vendor.mediatek.hardware.pq_aidl-V4-ndk.so',
     'vendor/lib64/vendor.mediatek.hardware.pq_aidl-V6-ndk.so'): blob_fixup()
        .replace_needed('android.hardware.graphics.common-V4-ndk.so', 'android.hardware.graphics.common-V7-ndk.so'),

    'vendor/lib64/mt6897/libpqconfig.so': blob_fixup()
        .replace_needed('android.hardware.sensors-V2-ndk.so', 'android.hardware.sensors-V3-ndk.so'),

    ('vendor/etc/init/android.hardware.graphics.allocator-V2-service-mediatek.rc',
     'vendor/etc/init/android.hardware.graphics.composer@3.2-service.rc' ): blob_fixup()
        .regex_replace('.*writepid.*\n', ''),

    ('odm/lib64/hw/displayfeature.default.so',
     'vendor/lib64/hw/mt6897/vendor.mediatek.hardware.pq_aidl-impl.so',
     'vendor/lib64/libaudiocloudctrl.so',
     'vendor/lib64/libpqxmlflagparser.so',
     'vendor/lib64/libpqxmlparser.so',
     'vendor/lib64/librt_extamp_intf.so',
     'vendor/lib64/libsilkybrightnesscore.so',
     'vendor/lib64/mt6897/libmmlpqImpl.so'): blob_fixup()
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v34.so'),

    'vendor/bin/mnld' : blob_fixup()
        .replace_needed('libmnl.so', 'libmnl_mtk.so'),

    'vendor/bin/hw/android.hardware.security.keymint@3.0-service.mitee': blob_fixup()
        .replace_needed('libcppcose_rkp.so', 'libcppcose_rkp_V3.so')
        .replace_needed('lib_android_keymaster_keymint_utils.so', 'lib_android_keymaster_keymint_utils_V3.so')
        .replace_needed('libkeymint.so', 'libkeymint_V3.so'),

    'vendor/lib64/libkeymint_V3.so': blob_fixup()
        .replace_needed('lib_android_keymaster_keymint_utils.so', 'lib_android_keymaster_keymint_utils_V3.so'),

    'vendor/lib64/libkeymint_remote_prov_support_V3.so': blob_fixup()
        .replace_needed('libbase.so', 'libbase-v34.so')
        .replace_needed('libcppcose_rkp.so', 'libcppcose_rkp_V3.so'),

    'odm/lib64/libmt_mitee.so': blob_fixup()
        .replace_needed('lib_android_keymaster_keymint_utils.so', 'lib_android_keymaster_keymint_utils_V3.so')
        .replace_needed('libkeymint.so', 'libkeymint_V3.so')
        .replace_needed('libkeymint_remote_prov_support.so', 'libkeymint_remote_prov_support_V3.so')
        .replace_needed('libkeymint_support.so', 'libkeymint_support_V3.so'),

    'vendor/bin/hw/android.hardware.media.c2@1.2-mediatek-64b': blob_fixup()
        .replace_needed('libcodec2_hidl@1.0.so', 'libcodec2_hidl@1.0-v34.so')
        .replace_needed('libcodec2_hidl@1.1.so', 'libcodec2_hidl@1.1-v34.so')
        .replace_needed('libcodec2_hidl@1.2.so', 'libcodec2_hidl@1.2-v34.so')
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so'),

    'vendor/etc/vintf/manifest/manifest_media_c2_V1_2_default.xml': blob_fixup()
        .regex_replace('.+dolby.+\n', ''),

    'vendor/lib64/libcodec2_fsr.so': blob_fixup()
        .replace_needed('android.hardware.graphics.common-V4-ndk.so', 'android.hardware.graphics.common-V7-ndk.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    'vendor/lib64/libcodec2_hidl@1.0-v34.so': blob_fixup()
        .replace_needed('libstagefright_bufferqueue_helper.so', 'libstagefright_bufferqueue_helper-v36.so')
        .replace_needed('libcodec2_hidl_plugin.so', 'libcodec2_hidl_plugin-v34.so')
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    'vendor/lib64/libcodec2_hidl@1.1-v34.so': blob_fixup()
        .replace_needed('libstagefright_bufferqueue_helper.so', 'libstagefright_bufferqueue_helper-v36.so')
        .replace_needed('libcodec2_hidl@1.0.so', 'libcodec2_hidl@1.0-v34.so')
        .replace_needed('libcodec2_hidl_plugin.so', 'libcodec2_hidl_plugin-v34.so')
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    'vendor/lib64/libcodec2_hidl@1.2-v34.so': blob_fixup()
        .replace_needed('libstagefright_bufferqueue_helper.so', 'libstagefright_bufferqueue_helper-v36.so')
        .replace_needed('libcodec2_hidl@1.0.so', 'libcodec2_hidl@1.0-v34.so')
        .replace_needed('libcodec2_hidl@1.1.so', 'libcodec2_hidl@1.1-v34.so')
        .replace_needed('libcodec2_hidl_plugin.so', 'libcodec2_hidl_plugin-v34.so')
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    ('vendor/lib64/libcodec2_hidl_plugin-v34.so',
     'vendor/lib64/libsfplugin_ccodec_utils-v34.so'): blob_fixup()
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so'),

    ('vendor/lib64/libcodec2_mtk_c2store.so',
     'vendor/lib64/libcodec2_mtk_vdec.so',
     'vendor/lib64/libcodec2_mtk_venc.so',
     'vendor/lib64/libcodec2_vpp_fa_plugin.so',
     'vendor/lib64/libcodec2_vpp_mi_plugin.so',
     'vendor/lib64/libcodec2_vpp_qt_plugin.so',
     'vendor/lib64/libcodec2_vpp_rs_plugin.so'): blob_fixup()
        .replace_needed('libcodec2_soft_common.so', 'libcodec2_soft_common-v34.so')
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so')
        .replace_needed('libformatter.so', 'libformatter_mtk.so')
        .replace_needed('libsfplugin_ccodec_utils.so', 'libsfplugin_ccodec_utils-v34.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    'vendor/lib64/libcodec2_soft_common-v34.so': blob_fixup()
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so')
        .replace_needed('libsfplugin_ccodec_utils.so', 'libsfplugin_ccodec_utils-v34.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    ('vendor/lib64/libcodec2_vpp_AIMEMC_plugin.so',
     'vendor/lib64/libcodec2_vpp_AISR_plugin.so'): blob_fixup()
        .replace_needed('android.hardware.graphics.common-V4-ndk.so', 'android.hardware.graphics.common-V7-ndk.so')
        .replace_needed('libcodec2_soft_common.so', 'libcodec2_soft_common-v34.so')
        .replace_needed('libcodec2_vndk.so', 'libcodec2_vndk-v34.so')
        .replace_needed('libsfplugin_ccodec_utils.so', 'libsfplugin_ccodec_utils-v34.so'),

    'vendor/lib64/libcodec2_vndk-v34.so': blob_fixup()
        .replace_needed('libui.so', 'libui-v34.so')
        .replace_needed('android.hardware.media.bufferpool2-V1-ndk.so', 'android.hardware.media.bufferpool2-V2-ndk.so'),

    'system_ext/priv-app/ImsService/ImsService.apk': blob_fixup()
        .apktool_patch('blob-patches/ImsService'),

    'system_ext/lib64/libimsma.so': blob_fixup()
        .replace_needed('libsink.so', 'libsink-mtk.so'),

    'system_ext/lib64/libsink-mtk.so': blob_fixup()
        .add_needed('libaudioclient_shim.so'),

    'odm/bin/hw/vendor.xiaomi.sensor.citsensorservice.aidl': blob_fixup()
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v34.so')
        .replace_needed('libui.so', 'libui-v34.so'),

    'system_ext/app/EngineerMode/EngineerMode.apk': blob_fixup()
        .apktool_patch('blob-patches/EngineerMode/'),

    'vendor/etc/init/tee-supplicant.rc': blob_fixup()
        .regex_replace('chown system system /dev/ufs-bsg0', 'chown root system /dev/ufs-bsg0'),

    'vendor/lib64/liboemcrypto.so': blob_fixup()
        .add_needed('liboemcrypto_shim.so'),

    'system_ext/lib64/vendor.mediatek.hardware.camera.isphal-V1-ndk.so': blob_fixup()
        .replace_needed('android.hardware.graphics.common-V6-ndk.so',
                    'android.hardware.graphics.common-V7-ndk.so'),

    ('system_ext/lib64/libcamera_algoup_jni.xiaomi.so',
     'system_ext/lib64/libcamera_mianode_jni.xiaomi.so',
     'system_ext/lib64/libcamera_ispinterface_jni.xiaomi.so'): blob_fixup()
        .add_needed('libgui_shim_miuicamera.so')
        .binary_regex_replace(b'\x08\xad\x40\xf9', b'\x08\xa9\x40\xf9'),

    'system_ext/priv-app/MiuiCamera/MiuiCamera.apk': blob_fixup()
        .call(miuicamera_patch, need_tmp_dir=False)
        .call(lambda ctx, file, file_path, *args, **kwargs: run_cmd(['split', '--bytes=20M', '-d', file_path, f'{file_path}.part'])),

    'vendor/lib64/mt6897/lib3a.awb.core.so': blob_fixup()
        .binary_regex_replace(
            b'\xe0\x03\x13\xaa\x1c\x46\x00\x94\xe0\x03\x1f\x5c\x2a',
            b'\xe0\x03\x13\xaa\x1c\x46\x00\x94\x4d\xc0\x00\x14')
        .binary_regex_replace(
            b'\xf3\x0f\x1e\xf8\xfd\x5c\x7b\x01\xa9\xfd\x43\x00\x91\x68\x61\x80\x52\x1f\x4c\x00\x71\x08\x00\xb0\x72\x08\x03\x00\x54\x4a\x09\x00\xb0\x4a\x01\x32\x91\x49\x51\x20\x8b\x5c\x28\x01\x40\xb9\x1f\x01\x00\x71\xe8\x03\x1f\x5c\x2a\x2c\x02\x00\x54\xe8\x03\x00\x5c\x2a\x53\x11\x08\x8b',
            b'\x88\x81\x9d\x52\x28\x00\xa0\x72\x68\x6a\x68\x78\x1f\x05\x00\x71\xc0\x00\x00\x54\x08\x84\x9d\x52\x28\x00\xa0\x72\x68\x6a\x68\x78\x1f\x05\x00\x71\xa1\x00\x00\x54\x60\x02\x40\xb9\x97\x89\xff\x97\x60\x02\x40\xb9\xb4\x8a\xff\x97\xe0\x03\x1f\x2a\xa5\x3f\xff\x17')
        .binary_regex_replace(
            b'\x7f\x18\x00\x71\xc1\xba\x00\x54\x5c\x09\x5c\x09\x40\x79\xf4\x03\x1f\x5c\x2a\x69\x92\x5c\x2a\x79\x08\x01\x40\xb9\x68\x46\x15\xb9\x6f\x06\x00\x14',
            b'\x7f\x18\x00\x71\xc1\xba\x00\x54\x59\x52\xff\x17\xf4\x03\x1f\x2a\x69\x92\x2a\x79\x08\x01\x40\xb9\x68\x46\x15\xb9\x6f\x06\x00\x14')
        .binary_regex_replace(
            b'\x6a\x8e\x40\xf8\xe8\x03\x1f\x5c\x2a\x8a\x01\x00\xb5\x5c\x20\x01\x00\xb9\xe0\x03\x13\xaa\x5c\x5d\xef\xff\x97\x60\x02\x40\xf9\x68\x61\x80\x52\x08\x00\xb0\x72\xa0\x00\x00\xb4\x02\x5c\x5b\x80\x52\xe1\x03\x1f\x5c\x2a\xb8\x15\xff\x97\xe8\x03\x1f\x5c\x2a\xfd\x5c\x7b\x41\xa9\xe0\x03\x08\x5c\x2a\xf3\x07\x42\xf8\xc0\x03\x5f\xd6\xf4\x4f\xbe\xa9\xfd\x5c\x7b\x01\xa9\xfd\x43\x00\x91\x49\x5c\x09\x00\xb0',
            b'\x09\x09\x40\x79\x69\x92\x2a\x79\x0b\x11\xc0\x39\x0c\x15\xc0\x39\x09\x01\x40\x79\x0a\x10\x80\x52\x7f\x05\x00\x71\x4d\x00\x00\x54\x4a\x09\xcb\x1a\x3f\x01\x0a\x6b\x29\x31\x8a\x1a\x69\x8a\x2a\x79\x09\x05\x40\x79\x0a\x0c\x80\x52\x9f\x05\x00\x71\x4d\x00\x00\x54\x4a\x09\xcc\x1a\x3f\x01\x0a\x6b\x29\x31\x8a\x1a\x69\x8e\x2a\x79\xf4\x03\x1f\x2a\x06\xb4\x00\x14'),
}  # fmt: skip

module = ExtractUtilsModule(
    'duchamp',
    'xiaomi',
    blob_fixups=blob_fixups,
    lib_fixups=lib_fixups,
    namespace_imports=namespace_imports,
    add_firmware_proprietary_file=True,
)

if __name__ == '__main__':
    utils = ExtractUtils.device(module)
    utils.run()
