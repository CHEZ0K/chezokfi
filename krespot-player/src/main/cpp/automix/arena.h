#ifndef AUTOMIX_ARENA_H
#define AUTOMIX_ARENA_H

#include <stddef.h>

/*
 * Bump allocator for one analysis window: every intermediate the window
 * needs is carved out of one contiguous block and the whole block goes
 * back in a single free, so the hot path never pays per-allocation
 * malloc/free. The arena hands out aligned slabs until it runs out, then
 * reports failure through a null return instead of throwing.
 */
struct AutomixArena;

struct AutomixArena* automix_arena_create(size_t capacity);

void automix_arena_destroy(struct AutomixArena* arena);

void* automix_arena_alloc(struct AutomixArena* arena, size_t bytes);

size_t automix_arena_used(const struct AutomixArena* arena);

size_t automix_arena_capacity(const struct AutomixArena* arena);

#endif
