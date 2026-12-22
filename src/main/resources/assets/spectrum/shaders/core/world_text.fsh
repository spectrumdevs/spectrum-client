#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef AFFECTED_BY_FOG_AND_LIGHT
#include <minecraft:fog.glsl>
layout(location = 0) in vec2 fogDistance;
#endif
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

layout(location = 1) in vec2 atlasUV;
layout(location = 2) flat in vec4 fillColor;
layout(location = 3) flat in vec4 outlineColor;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

void main() {
    // At a distance the mip chain already integrates the ink. Under magnification each
    // channel is a narrow distance field, reconstructed to a single screen-pixel edge.
    vec2 fields = texture(Sampler0, atlasUV).rg;
    vec2 uv = atlasUV * vec2(textureSize(Sampler0, 0));
    vec2 dx = dFdx(uv);
    vec2 dy = dFdy(uv);
    float scale = inversesqrt(max(max(dot(dx, dx), dot(dy, dy)), 0.000001));
    vec2 coverage = clamp((fields - 0.5) * max(1.0, 3.0 * scale) + 0.5, 0.0, 1.0);
    float fill = coverage.r * fillColor.a;
    float stroke = max(0.0, coverage.g - coverage.r) * outlineColor.a;
    float alpha = fill + stroke;
    if (alpha < 0.0039) discard;

#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, alpha);
#else
    vec4 color = vec4(fillColor.rgb, alpha);
    if (outlineColor.a > 0.0) {
        color.rgb = mix(fillColor.rgb, outlineColor.rgb, stroke / alpha);
    }
#ifdef AFFECTED_BY_FOG_AND_LIGHT
    color = apply_fog(color, fogDistance.x, fogDistance.y,
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
#endif
#ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
#endif
    fragColor = color;
#endif
}
