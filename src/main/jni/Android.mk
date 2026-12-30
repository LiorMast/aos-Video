# Builds soundbands.c. FFmpeg is the one of the player, which MediaLib puts in the app:
# only linked here, since the app can't have it twice.

LOCAL_PATH := $(call my-dir)
FFMPEG_DIR := $(LOCAL_PATH)/../../../../native/prebuilt/ffmpeg/dist-full-$(TARGET_ARCH_ABI)

include $(CLEAR_VARS)
LOCAL_MODULE := soundbands
LOCAL_SRC_FILES := soundbands.c
LOCAL_CFLAGS := -O2 -Wall
LOCAL_C_INCLUDES := $(FFMPEG_DIR)/include
LOCAL_LDFLAGS := -L$(FFMPEG_DIR)/lib -Wl,-z,max-page-size=16384
LOCAL_LDLIBS := -lavformat -lavcodec -lswresample -lavutil -lm
include $(BUILD_SHARED_LIBRARY)
