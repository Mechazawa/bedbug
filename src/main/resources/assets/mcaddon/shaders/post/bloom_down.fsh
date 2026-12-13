#version 330

in vec2 texCoord;

out vec4 fragColor;

#moj_import <mcaddon:transfer.glsl>
#moj_import <mcaddon:post_chain.glsl>
#moj_import <mcaddon:local_exposure.glsl>
#moj_import <mcaddon:local_block.glsl>
#moj_import <mcaddon:bloom.glsl>
#moj_import <mcaddon:bloom_from_level.glsl>
#moj_import <mcaddon:bloom_down.glsl>
