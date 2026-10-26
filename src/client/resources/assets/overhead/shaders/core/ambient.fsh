#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in float vertexDistance;
layout(location = 3) in vec2 materialUv;
uniform sampler2D Sampler0;
#ifdef DH_LOD_DEPTH
layout(location = 2) in vec2 lodClipDepth;
uniform sampler2D OverheadLodDepth;
#endif
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

void main() {
#ifdef DH_LOD_DEPTH
    // Compare in DH's actual attachment convention, not Minecraft's near/far projection.
    vec2 lodUv = gl_FragCoord.xy / vec2(textureSize(OverheadLodDepth, 0));
    float terrainDepth = texture(OverheadLodDepth, lodUv).r;
    if (lodClipDepth.y > 0.0) {
        float sceneryDepth = lodClipDepth.x / lodClipDepth.y;
#ifndef DH_ZERO_TO_ONE
        sceneryDepth = sceneryDepth * 0.5 + 0.5;
#endif
#ifdef DH_REVERSE_Z
        if (terrainDepth > 0.0 && sceneryDepth < terrainDepth - 0.000002) discard;
#else
        if (terrainDepth < 1.0 && sceneryDepth > terrainDepth + 0.000002) discard;
#endif
    }
#endif
    float environmentalFog = linear_fog_value(vertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd);
    vec4 color = vertexColor * texture(Sampler0, materialUv);
    int material = int(floor(materialUv.x * 16.0)) + int(floor(materialUv.y * 16.0)) * 16;
    bool luminous = material == 4 || (material >= 9 && material <= 14) || material == 40 || (material >= 61 && material <= 65);
    color.rgb = mix(color.rgb, FogColor.rgb, environmentalFog * FogColor.a * (luminous ? 0.25 : 1.0));
    // Sky scenery uses the same outer fog range as sky rendering, not the terrain chunk cutoff.
#ifndef LOD_SKY
    float skyFar = material == 5 ? max(FogSkyEnd, 512.0) : FogSkyEnd;
    color.a *= 1.0 - linear_fog_value(vertexDistance, skyFar * 0.75, skyFar);
#endif
    // Emissive ocean organisms retain a faint scattering tail in water fog. Depth
    // testing still hides them behind terrain; the ordinary sky-distance fade remains.
    color.a *= 1.0 - environmentalFog * (luminous ? 0.45 : 1.0);
    if (color.a < 0.002) discard;
#ifdef DITHER_FADE
    // Fade opaque silhouettes without writing an invisible rectangular depth surface.
    const float bayer[16] = float[16](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0,
                                    3.0, 11.0, 1.0, 9.0, 15.0, 7.0, 13.0, 5.0);
    ivec2 pixel = ivec2(gl_FragCoord.xy) & 3;
    if (color.a < (bayer[pixel.y * 4 + pixel.x] + 0.5) / 16.0) discard;
    color.a = 1.0;
#endif
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
#else
#ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
#endif
    fragColor = color;
#endif
}
