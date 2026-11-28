#include "anps3/ppu.hpp"

#include <cstdint>

namespace anps3 {
namespace {
std::int32_t sign_extend_16(std::uint32_t value) noexcept {
    return static_cast<std::int16_t>(value & 0xffffu);
}

std::int64_t sign_extend_branch(std::uint32_t value, std::uint32_t mask, std::uint32_t sign, std::int64_t range) noexcept {
    const std::uint32_t displacement = value & mask;
    return (displacement & sign)
        ? static_cast<std::int64_t>(displacement) - range
        : static_cast<std::int64_t>(displacement);
}

bool branch_condition(PpuState& state, std::uint32_t bo, std::uint32_t bi) noexcept {
    bool ctrOk = true;
    if ((bo & 0x04u) == 0) {
        --state.ctr;
        ctrOk = ((state.ctr != 0) != ((bo & 0x02u) != 0));
    }

    bool conditionOk = true;
    if ((bo & 0x10u) == 0) {
        const std::uint32_t bit = (state.cr >> (31u - bi)) & 1u;
        conditionOk = (bit == ((bo & 0x08u) != 0 ? 1u : 0u));
    }
    return ctrOk && conditionOk;
}

void set_cr_field(PpuState& state, std::uint32_t field, bool less, bool greater, bool equal) noexcept {
    const std::uint32_t shift = 28u - field * 4u;
    const std::uint32_t so = (state.xer >> 31u) & 1u;
    const std::uint32_t value = (less ? 8u : 0u) | (greater ? 4u : 0u) | (equal ? 2u : 0u) | so;
    state.cr = (state.cr & ~(0xFu << shift)) | (value << shift);
}
} // namespace

GuestMemory::GuestMemory(std::size_t size) : bytes_(size, 0) {}
std::size_t GuestMemory::size() const noexcept { return bytes_.size(); }

bool GuestMemory::read8(std::uint64_t address, std::uint8_t& value) const noexcept {
    if (address >= bytes_.size()) return false;
    value = bytes_[static_cast<std::size_t>(address)];
    return true;
}

bool GuestMemory::write8(std::uint64_t address, std::uint8_t value) noexcept {
    if (address >= bytes_.size()) return false;
    bytes_[static_cast<std::size_t>(address)] = value;
    return true;
}

bool GuestMemory::read16(std::uint64_t address, std::uint16_t& value) const noexcept {
    if ((address & 1u) != 0 || address > bytes_.size() || bytes_.size() - static_cast<std::size_t>(address) < 2)
        return false;
    const auto p = static_cast<std::size_t>(address);
    value = static_cast<std::uint16_t>((static_cast<std::uint16_t>(bytes_[p]) << 8) | bytes_[p + 1]);
    return true;
}

bool GuestMemory::write16(std::uint64_t address, std::uint16_t value) noexcept {
    if ((address & 1u) != 0 || address > bytes_.size() || bytes_.size() - static_cast<std::size_t>(address) < 2)
        return false;
    const auto p = static_cast<std::size_t>(address);
    bytes_[p] = static_cast<std::uint8_t>(value >> 8);
    bytes_[p + 1] = static_cast<std::uint8_t>(value);
    return true;
}

bool GuestMemory::read32(std::uint64_t address, std::uint32_t& value) const noexcept {
    if ((address & 3u) != 0 || address > bytes_.size() || bytes_.size() - static_cast<std::size_t>(address) < 4)
        return false;
    const auto p = static_cast<std::size_t>(address);
    value = (static_cast<std::uint32_t>(bytes_[p]) << 24)
          | (static_cast<std::uint32_t>(bytes_[p + 1]) << 16)
          | (static_cast<std::uint32_t>(bytes_[p + 2]) << 8)
          | static_cast<std::uint32_t>(bytes_[p + 3]);
    return true;
}

bool GuestMemory::write32(std::uint64_t address, std::uint32_t value) noexcept {
    if ((address & 3u) != 0 || address > bytes_.size() || bytes_.size() - static_cast<std::size_t>(address) < 4)
        return false;
    const auto p = static_cast<std::size_t>(address);
    bytes_[p] = static_cast<std::uint8_t>(value >> 24);
    bytes_[p + 1] = static_cast<std::uint8_t>(value >> 16);
    bytes_[p + 2] = static_cast<std::uint8_t>(value >> 8);
    bytes_[p + 3] = static_cast<std::uint8_t>(value);
    return true;
}

bool GuestMemory::load(std::uint64_t address, const std::uint8_t* data, std::size_t length) noexcept {
    if (data == nullptr || address > bytes_.size() || length > bytes_.size() - static_cast<std::size_t>(address))
        return false;
    for (std::size_t i = 0; i < length; ++i)
        bytes_[static_cast<std::size_t>(address) + i] = data[i];
    return true;
}

PpuInterpreter::PpuInterpreter(GuestMemory& memory) noexcept : memory_(memory) {}

void PpuInterpreter::reset(std::uint64_t entry) noexcept {
    state_ = PpuState{};
    state_.pc = entry;
}

const PpuState& PpuInterpreter::state() const noexcept { return state_; }
PpuState& PpuInterpreter::state() noexcept { return state_; }

StepResult PpuInterpreter::step() noexcept {
    if (state_.halted) return StepResult::Halted;

    std::uint32_t instruction = 0;
    if (!memory_.read32(state_.pc, instruction)) {
        state_.fault = "Instruction fetch outside guest memory or unaligned";
        state_.halted = true;
        return StepResult::MemoryFault;
    }

    const std::uint64_t currentPc = state_.pc;
    state_.pc += 4;

    const std::uint32_t opcode = instruction >> 26;
    const std::uint32_t rt = (instruction >> 21) & 31u;
    const std::uint32_t ra = (instruction >> 16) & 31u;
    const std::uint32_t rb = (instruction >> 11) & 31u;
    const std::uint32_t immediate = instruction & 0xffffu;
    const std::uint64_t base = ra == 0 ? 0 : state_.gpr[ra];

    switch (opcode) {
    case 10: // cmplwi
    case 11: { // cmpwi
        const std::uint32_t field = (instruction >> 23) & 7u;
        const std::uint64_t lhs = state_.gpr[ra];
        if (opcode == 11) {
            const auto signedLhs = static_cast<std::int64_t>(lhs);
            const auto signedRhs = static_cast<std::int64_t>(sign_extend_16(immediate));
            set_cr_field(state_, field, signedLhs < signedRhs, signedLhs > signedRhs, signedLhs == signedRhs);
        } else {
            set_cr_field(state_, field, lhs < immediate, lhs > immediate, lhs == immediate);
        }
        return StepResult::Executed;
    }
    case 14: // addi
        state_.gpr[rt] = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        return StepResult::Executed;
    case 15: // addis
        state_.gpr[rt] = base + (static_cast<std::int64_t>(sign_extend_16(immediate)) * 65536ll);
        return StepResult::Executed;
    case 16: { // bc
        const std::uint32_t bo = (instruction >> 21) & 31u;
        const std::uint32_t bi = (instruction >> 16) & 31u;
        const std::int64_t displacement = sign_extend_branch(instruction, 0x0000fffcu, 0x00008000u, 0x00010000ll);
        const bool absolute = (instruction & 2u) != 0;
        const bool link = (instruction & 1u) != 0;
        if (branch_condition(state_, bo, bi)) {
            if (link) state_.lr = state_.pc;
            state_.pc = absolute ? static_cast<std::uint64_t>(displacement)
                                 : static_cast<std::uint64_t>(static_cast<std::int64_t>(currentPc) + displacement);
        }
        return StepResult::Executed;
    }
    case 18: { // b
        const std::int64_t displacement = sign_extend_branch(instruction, 0x03fffffcu, 0x02000000u, 0x04000000ll);
        const bool absolute = (instruction & 2u) != 0;
        const bool link = (instruction & 1u) != 0;
        if (link) state_.lr = state_.pc;
        state_.pc = absolute ? static_cast<std::uint64_t>(displacement)
                             : static_cast<std::uint64_t>(static_cast<std::int64_t>(currentPc) + displacement);
        return StepResult::Executed;
    }
    case 24: // ori
        state_.gpr[ra] = state_.gpr[rt] | immediate;
        return StepResult::Executed;
    case 25: // oris
        state_.gpr[ra] = state_.gpr[rt] | (static_cast<std::uint64_t>(immediate) << 16);
        return StepResult::Executed;
    case 32: { // lwz
        const std::uint64_t address = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        std::uint32_t value = 0;
        if (!memory_.read32(address, value)) {
            state_.fault = "lwz read outside guest memory or unaligned";
            state_.halted = true;
            return StepResult::MemoryFault;
        }
        state_.gpr[rt] = static_cast<std::uint64_t>(static_cast<std::int64_t>(static_cast<std::int32_t>(value)));
        return StepResult::Executed;
    }
    case 34: { // lbz
        const std::uint64_t address = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        std::uint8_t value = 0;
        if (!memory_.read8(address, value)) {
            state_.fault = "lbz read outside guest memory";
            state_.halted = true;
            return StepResult::MemoryFault;
        }
        state_.gpr[rt] = value;
        return StepResult::Executed;
    }
    case 36: { // stw
        const std::uint64_t address = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        if (!memory_.write32(address, static_cast<std::uint32_t>(state_.gpr[rt]))) {
            state_.fault = "stw write outside guest memory or unaligned";
            state_.halted = true;
            return StepResult::MemoryFault;
        }
        return StepResult::Executed;
    }
    case 38: { // stb
        const std::uint64_t address = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        if (!memory_.write8(address, static_cast<std::uint8_t>(state_.gpr[rt]))) {
            state_.fault = "stb write outside guest memory";
            state_.halted = true;
            return StepResult::MemoryFault;
        }
        return StepResult::Executed;
    }
    case 40: { // lhz
        const std::uint64_t address = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        std::uint16_t value = 0;
        if (!memory_.read16(address, value)) {
            state_.fault = "lhz read outside guest memory or unaligned";
            state_.halted = true;
            return StepResult::MemoryFault;
        }
        state_.gpr[rt] = value;
        return StepResult::Executed;
    }
    case 44: { // sth
        const std::uint64_t address = base + static_cast<std::int64_t>(sign_extend_16(immediate));
        if (!memory_.write16(address, static_cast<std::uint16_t>(state_.gpr[rt]))) {
            state_.fault = "sth write outside guest memory or unaligned";
            state_.halted = true;
            return StepResult::MemoryFault;
        }
        return StepResult::Executed;
    }
    case 31: {
        const std::uint32_t xo = (instruction >> 1) & 0x3ffu;
        if (xo == 266) { // add
            state_.gpr[rt] = state_.gpr[ra] + state_.gpr[rb];
            return StepResult::Executed;
        }
        if (xo == 444) { // or
            state_.gpr[ra] = state_.gpr[rt] | state_.gpr[rb];
            return StepResult::Executed;
        }
        break;
    }
    case 19: {
        const std::uint32_t xo = (instruction >> 1) & 0x3ffu;
        if (xo == 16) { // bclr
            const std::uint32_t bo = (instruction >> 21) & 31u;
            const std::uint32_t bi = (instruction >> 16) & 31u;
            const std::uint64_t target = state_.lr & ~std::uint64_t{3};
            const bool link = (instruction & 1u) != 0;
            if (branch_condition(state_, bo, bi)) {
                if (link) state_.lr = state_.pc;
                state_.pc = target;
            }
            return StepResult::Executed;
        }
        break;
    }
    default:
        break;
    }

    state_.fault = "Unsupported PowerPC instruction";
    state_.halted = true;
    return StepResult::UnsupportedInstruction;
}

} // namespace anps3
