#include "anps3/ppu.hpp"

#include <cassert>
#include <cstdint>
#include <iostream>

using namespace anps3;

static void test_big_endian_memory() {
    GuestMemory memory(64);
    assert(memory.write8(1, 0xAB));
    assert(memory.write16(2, 0xCDEF));
    assert(memory.write32(4, 0x12345678u));
    std::uint8_t b = 0;
    std::uint16_t h = 0;
    std::uint32_t w = 0;
    assert(memory.read8(1, b) && b == 0xAB);
    assert(memory.read16(2, h) && h == 0xCDEF);
    assert(memory.read32(4, w) && w == 0x12345678u);
    assert(!memory.read16(3, h));
    assert(!memory.read32(63, w));
}

static void test_addi_and_add() {
    GuestMemory memory(64);
    assert(memory.write32(0, (14u << 26) | (3u << 21) | 7u));
    assert(memory.write32(4, (14u << 26) | (4u << 21) | 5u));
    assert(memory.write32(8, (31u << 26) | (5u << 21) | (3u << 16) | (4u << 11) | (266u << 1)));
    PpuInterpreter cpu(memory);
    cpu.reset(0);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.state().gpr[5] == 12);
}

static void test_compare_and_conditional_branch() {
    GuestMemory memory(64);
    // r3 = 9
    assert(memory.write32(0, (14u << 26) | (3u << 21) | 9u));
    // cmpwi cr0, r3, 9
    assert(memory.write32(4, (11u << 26) | (3u << 16) | 9u));
    // beq +8: bc BO=12, BI=2 (CR0 EQ), BD=8
    assert(memory.write32(8, (16u << 26) | (12u << 21) | (2u << 16) | (8u << 2)));
    // skipped instruction would set r4=1
    assert(memory.write32(12, (14u << 26) | (4u << 21) | 1u));
    // target sets r4=2
    assert(memory.write32(16, (14u << 26) | (4u << 21) | 2u));
    PpuInterpreter cpu(memory);
    cpu.reset(0);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.state().pc == 16);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.state().gpr[4] == 2);
}

static void test_load_store_widths() {
    GuestMemory memory(64);
    // r3 = 0x1234
    assert(memory.write32(0, (14u << 26) | (3u << 21) | 0x1234u));
    // sth r3, 32(r0)
    assert(memory.write32(4, (44u << 26) | (3u << 21) | 32u));
    // lhz r4, 32(r0)
    assert(memory.write32(8, (40u << 26) | (4u << 21) | 32u));
    PpuInterpreter cpu(memory);
    cpu.reset(0);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.step() == StepResult::Executed);
    assert(cpu.state().gpr[4] == 0x1234u);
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
    test_compare_and_conditional_branch();
    test_load_store_widths();
    test_memory_fault_stops_cpu();
    std::cout << "AnPS3 core tests passed\n";
    return 0;
}
