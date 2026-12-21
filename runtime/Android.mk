LOCAL_PATH := $(call my-dir)
NEST_CPP := ../../upstream/NestSpace/app/src/main/cpp
include $(CLEAR_VARS)
LOCAL_MODULE := nestspace_runtime
LOCAL_CPPFLAGS := -std=c++17 -fvisibility=hidden -fexceptions -frtti
LOCAL_C_INCLUDES := $(LOCAL_PATH)/$(NEST_CPP)/core/include
NEST_SOURCES := core/native_environment_state.cpp core/native_dependency_loader.cpp \
    hooks/libc/native_libc_hooks.cpp hooks/java/native_core_file_bridge.cpp hooks/elf/native_elf_hooks.cpp \
    core/dex_file_trace.cpp core/complete_static_field.cpp
ifeq ($(TARGET_ARCH_ABI),arm64-v8a)
NEST_SOURCES += crash/native_crash_trace.cpp core/late_jni_trace.cpp
else
NEST_SOURCES += crash/native_crash_trace_generic.cpp core/late_jni_trace_generic.cpp
endif
LOCAL_SRC_FILES := build/generated/nestspace/cpp/native_environment.cpp $(addprefix $(NEST_CPP)/,$(NEST_SOURCES))
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)
