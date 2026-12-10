#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

#include <mcaddon:transfer.glsl>
#include <mcaddon:view_ray.glsl>
#include <mcaddon:post_chain.glsl>
#include <mcaddon:sky_scattering.glsl>
#include <mcaddon:sky_pass.glsl>
