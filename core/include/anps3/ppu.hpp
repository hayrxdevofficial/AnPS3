#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace anps3 {

enum class StepResult {
    Executed,
    Halted,
    UnsupportedInstruction,
    MemoryFault
};

class GuestMemory {
public:
    explicit GuestMemory(std::size_t size);

    std::size_t size() const noexcept;
    bool read8(std::uint64_t address, std::uint8_t& value) const noexcept;
    bool write8(std::uint64_t address, std::uint8_t value) noexcept;
    bool read16(std::uint64_t address, std::uint16_t& value) const noexcept;
    bool write16(std::uint64_t address, std::uint16_t value) noexcept;
    bool read32(std::uint64_t address, std::uint32_t& value) const noexcept;
    bool write32(std::uint64_t address, std::uint32_t value) noexcept;
    bool load(std::uint64_t address, const std::uint8_t* data, std::size_t length) noexcept;

private:
    std::vector<std::uint8_t> bytes_;
};

struct PpuState {
    std::array<std::uint64_t, 32> gpr{};
    std::uint64_t pc = 0;
    std::uint64_t lr = 0;
    std::uint64_t ctr = 0;
    std::uint32_t cr = 0;
    std::uint32_t xer = 0;
    bool halted = false;
    std::string fault;
};

class PpuInterpreter {
public:
    explicit PpuInterpreter(GuestMemory& memory) noexcept;
    void reset(std::uint64_t entry) noexcept;
    StepResult step() noexcept;
    const PpuState& state() const noexcept;
    PpuState& state() noexcept;

private:
    GuestMemory& memory_;
    PpuState state_;
};

} // namespace anps3
