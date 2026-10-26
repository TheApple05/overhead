#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) out vec2 materialUv;
#ifdef DH_LOD_DEPTH
layout(location = 3) in vec2 UV3;
layout(location = 2) out vec2 lodClipDepth;
#endif
layout(location = 0) out vec4 vertexColor;
layout(location = 1) out float vertexDistance;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color * ColorModulator;
    vertexDistance = length(Position);
    materialUv = UV0;
#ifdef DH_LOD_DEPTH
    lodClipDepth = UV3;
#endif
}
