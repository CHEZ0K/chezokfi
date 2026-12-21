#include "arena.h"

#include <cstdlib>

namespace {

const size_t ALIGNMENT = 32;

size_t aligned(size_t bytes) {
    return ((bytes + ALIGNMENT - 1) / ALIGNMENT) * ALIGNMENT;
}

}  // namespace

struct AutomixArena {
    char* block;
    size_t capacity;
    size_t used;
};

struct AutomixArena* automix_arena_create(size_t capacity) {
    if (capacity == 0) return nullptr;
    void* block = std::malloc(capacity);
    if (block == nullptr) return nullptr;
    auto arena = static_cast<struct AutomixArena*>(std::malloc(sizeof(struct AutomixArena)));
    if (arena == nullptr) {
        std::free(block);
        return nullptr;
    }
    arena->block = static_cast<char*>(block);
    arena->capacity = capacity;
    arena->used = 0;
    return arena;
}

void automix_arena_destroy(struct AutomixArena* arena) {
    if (arena == nullptr) return;
    std::free(arena->block);
    std::free(arena);
}

void* automix_arena_alloc(struct AutomixArena* arena, size_t bytes) {
    if (arena == nullptr || bytes == 0) return nullptr;
    const size_t taken = aligned(bytes);
    if (arena->used + taken > arena->capacity) return nullptr;
    void* slab = arena->block + arena->used;
    arena->used += taken;
    return slab;
}

size_t automix_arena_used(const struct AutomixArena* arena) {
    return arena == nullptr ? 0 : arena->used;
}

size_t automix_arena_capacity(const struct AutomixArena* arena) {
    return arena == nullptr ? 0 : arena->capacity;
}
