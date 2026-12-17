#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec2 flowUV;
out vec4 waveColor;
void main(){
 gl_Position=ProjMat*ModelViewMat*vec4(Position,1.0);
 flowUV=UV0;waveColor=Color;
}
