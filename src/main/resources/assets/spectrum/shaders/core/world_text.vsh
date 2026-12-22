#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#ifdef AFFECTED_BY_FOG_AND_LIGHT
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>

uniform sampler2D Sampler2;
layout(location = 3) in ivec2 UV2;
layout(location = 0) out vec2 fogDistance;
#endif

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 4) in ivec2 UV1;

layout(location = 1) out vec2 atlasUV;
layout(location = 2) flat out vec4 fillColor;
layout(location = 3) flat out vec4 outlineColor;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    atlasUV = UV0;
    vec4 light = ColorModulator;
#ifdef AFFECTED_BY_FOG_AND_LIGHT
    fogDistance = vec2(fog_spherical_distance(Position), fog_cylindrical_distance(Position));
    light *= sample_lightmap(Sampler2, UV2);
#endif
    fillColor = Color * light;
    ivec4 argb = ivec4(UV1.y, UV1.x >> 8, UV1.x, UV1.y >> 8);
    outlineColor = vec4(argb & 255) * (1.0 / 255.0) * light;
}
