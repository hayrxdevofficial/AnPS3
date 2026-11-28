#include "anps3/ppu.hpp"

#include <cassert>
#include <cstdint>
#include <iostream>

using namespace anps3;

static void test_big_endian_memory() {
    GuestMemory memory(64);
    assert(memory.write32(4, 0x12345678u));
    std::uint32_t value = 0;
    assert(memory.read32(4, value));
    assert(value == 0x12345678u);
    assert(!memory.read32(63, value));
}

static void test_addi_and_add() {
    GuestMemory memory(64);
    // addi r3, r0, 7
    assert(memory.write32(0, (14u << 26) | (3u << 21) | 7u));
    // addi r4, r0, 5
    assert(memory.write32(4, (14u << 26) | (4u << 21) | 5u));
    // add r5, r3, r4 (XO=266)
    assert(memory.write32(8, (31u << 26) | (5u << 21) | (3u << 16) | (4u << 11) | (266u << 1)));

    PpuInterpreter cpu(memory);
    cpu.reset(0);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.state().gpr[5] == 12);
}

static void test_memory_fault_stops_cpu() {
    GuestMemory memory(8);
    PpuInterpreter cpu(memory);
    cpu.reset(8);
    assert(cpu.step() == StepResult::MemoryFault);
    assert(cpu.state().halted);
}

int main() {
    test_big_endian_memory();
    test_addi_and_add();
    test_memory_fault_stops_cpu();
    std::cout << "AnPS3 core tests passed\n";
    return 0;
}
