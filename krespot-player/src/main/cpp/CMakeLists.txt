cmake_minimum_required(VERSION 4.1.2)
project(quackify_native C CXX)

# Root of the player module's native code: one CMake invocation builds every
# engine library the module ships. Each engine keeps its own directory, its
# own target and its own implementation — nothing of one is shared with the
# other beyond the build invocation.
add_subdirectory(automix)
add_subdirectory(loudness)
