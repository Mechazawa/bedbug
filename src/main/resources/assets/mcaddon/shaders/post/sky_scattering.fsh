#version 330

in vec2 texCoord;

out vec4 fragColor;

#moj_import <mcaddon:transfer.glsl>
#moj_import <mcaddon:view_ray.glsl>
#moj_import <mcaddon:post_chain.glsl>
#moj_import <mcaddon:sky_scattering.glsl>
#moj_import <mcaddon:sky_pass.glsl>
