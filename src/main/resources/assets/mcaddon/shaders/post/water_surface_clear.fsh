#version 330

in vec2 texCoord;

out vec4 fragColor;

#define CLEAR_SURFACE

#moj_import <mcaddon:transfer.glsl>
#moj_import <mcaddon:volume.glsl>
#moj_import <mcaddon:view_ray.glsl>
#moj_import <mcaddon:water_biomes.glsl>
#moj_import <mcaddon:water_light.glsl>
#moj_import <mcaddon:sky_reflection.glsl>
#moj_import <mcaddon:water_surface.glsl>
