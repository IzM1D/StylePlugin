#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

#ifdef IS_GUI
uniform sampler2D Sampler0;

vec2 hudCorner(vec2 uv) {
    // Every HUD bitmap has invisible corner tags. Unlike a global vertex number,
    // these travel with its UVs through batching, base-vertex offsets and reordering.
    ivec2 pixel = ivec2(uv * vec2(textureSize(Sampler0, 0)));
    return step(vec2(0.5), texelFetch(Sampler0, pixel, 0).rg);
}

float hudPopScale(float frame) {
    // 0.65 -> 1.35 in 100 ms, then settle to 1.0 over the next 400 ms at 20 TPS.
    if (frame <= 2.0) return mix(0.65, 1.35, 1.0 - pow(1.0 - frame / 2.0, 3.0));
    return mix(1.35, 1.0, smoothstep(2.0, 10.0, frame));
}
#endif

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
    texCoord0 = UV0;

#ifdef IS_GUI
    // Reserved HUD colors, kept in sync with StyleHud.java. Other text uses vanilla math.
    ivec3 rgb = ivec3(round(Color.rgb * 255.0));
    bool hud = all(equal(rgb, ivec3(254, 221, 72)))
        || all(equal(rgb, ivec3(238, 65, 66)))
        || all(equal(rgb, ivec3(76, 230, 119)));
    // Transition colors are metadata only; the bitmap still supplies its style color.
    bool animated = rgb.r == 253 && rgb.g == 254
        && (rgb.b <= 9 || (rgb.b >= 16 && rgb.b <= 101 && (rgb.b - 16) % 8 <= 5));
    if (hud || animated) {
        float scale = 1.0;
        float opacity = 1.0;
        if (animated) {
            if (rgb.b < 16) {
                scale = hudPopScale(float(rgb.b));
            } else {
                int code = rgb.b - 16;
                scale = hudPopScale(float(code / 8));
                opacity = 1.0 - smoothstep(0.0, 6.0, float(code % 8));
            }
        }
        vec2 corner = hudCorner(UV0);
        // 64 GUI pixels, 12 px from the top/right at every resolution and GUI scale.
        vec2 screen = vec2(2.0 / ProjMat[0][0], -2.0 / ProjMat[1][1]);
        vec2 center = vec2(screen.x - 44.0, 44.0);
        vec2 pixel = center + (corner - 0.5) * 64.0 * scale;
        gl_Position.xy = vec2(pixel.x * 2.0 / screen.x - 1.0,
            1.0 - pixel.y * 2.0 / screen.y) * gl_Position.w;
        // Textures contain the actual colors, outlines and antialiasing.
        vertexColor = vec4(1.0, 1.0, 1.0, Color.a * opacity);
    }
#endif
}
