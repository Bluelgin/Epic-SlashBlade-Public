#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec2 faultUV;
out vec4 faultColor;
void main(){
 gl_Position=ProjMat*ModelViewMat*vec4(Position,1.0);
 faultUV=UV0;faultColor=Color;
}
