#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

#ifdef TEXTURED
uniform sampler2D Sampler0;
#endif

layout(location = 0) in vec2 localPosition;
layout(location = 1) flat in vec4 vertexColor;
layout(location = 2) flat in vec4 dimensions;
layout(location = 3) flat in ivec2 shape;

layout(location = 0) out vec4 fragColor;

float roundedBoxDistance(vec2 position, vec2 halfSize, float radius) {
    vec2 offset = abs(position) - halfSize + radius;
    return length(max(offset, 0.0)) + min(max(offset.x, offset.y), 0.0) - radius;
}

float coverage(float edge) {
    return clamp(0.5 - edge / max(fwidth(edge), 1e-6), 0.0, 1.0);
}

void main() {
    vec2 halfSize = dimensions.xy;
    float alpha;
    if (shape.y != 0) {
        alpha = coverage(length(localPosition / halfSize) - 1.0);
    } else {
        int corner = localPosition.y < 0.0 ? (localPosition.x < 0.0 ? 1 : 2)
                                          : (localPosition.x < 0.0 ? 8 : 4);
        float radius = (shape.x & corner) != 0 ? dimensions.z : 0.0;
        alpha = coverage(roundedBoxDistance(localPosition, halfSize, radius));
        float stroke = dimensions.w;
        if (stroke > 0.0) {
            float inner = roundedBoxDistance(localPosition, halfSize - stroke, max(radius - stroke, 0.0));
            alpha = max(alpha - coverage(inner), 0.0);
        }
    }

    fragColor = vertexColor * ColorModulator;
#ifdef TEXTURED
    vec2 uv = 0.5 + vec2(0.5, -0.5) * localPosition / halfSize;
    fragColor.rgb *= texture(Sampler0, uv).rgb;
#endif
    fragColor.a *= alpha;
}
