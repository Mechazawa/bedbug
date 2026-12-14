#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

#include <mcaddon:transfer.glsl>
#include <mcaddon:post_chain.glsl>
#include <mcaddon:local_exposure.glsl>
#include <mcaddon:local_block.glsl>
#include <mcaddon:bloom.glsl>
#include <mcaddon:bloom_from_frame.glsl>
#include <mcaddon:bloom_down.glsl>
