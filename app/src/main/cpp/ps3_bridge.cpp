#include <jni.h>
#include "anps3/ppu.hpp"
#include <cstdint>

extern "C" JNIEXPORT jboolean JNICALL
Java_com_hayrxdev_anps3_Ps3CoreDiagnostics_nativeRunPpuSmokeTest(JNIEnv*, jobject) {
    anps3::GuestMemory memory(4096);
    // PPC64 addi r3, r0, 42 encoded in big-endian instruction order.
    const std::uint32_t instruction = (14u << 26) | (3u << 21) | 42u;
    const std::uint8_t bytes[4] = {
        static_cast<std::uint8_t>(instruction >> 24),
        static_cast<std::uint8_t>(instruction >> 16),
        static_cast<std::uint8_t>(instruction >> 8),
        static_cast<std::uint8_t>(instruction)
    };
    if (!memory.load(0, bytes, sizeof(bytes))) return JNI_FALSE;
    anps3::PpuInterpreter cpu(memory);
    cpu.reset(0);
    const auto result = cpu.step();
    return result == anps3::StepResult::Executed && cpu.state().gpr[3] == 42
        ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_hayrxdev_anps3_Ps3CoreDiagnostics_nativeGetCoreVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("AnPS3 PPU interpreter foundation 0.1");
}
