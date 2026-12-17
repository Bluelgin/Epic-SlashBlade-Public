#version 150
// Original layered steel-light energy. UV.x carries per-wave observed-age flow.
uniform vec4 ColorModulator;
in vec2 flowUV;
in vec4 waveColor;
out vec4 fragColor;
void main(){
 float u=flowUV.x,v=flowUV.y;
 float warp=sin(u*19.0-v*5.0)*.55+sin(u*43.0+v*8.0)*.22;
 float field=.5+.25*sin(u*57.0-v*17.0+warp)+.17*sin(u*127.0+v*31.0);
 float vein=pow(max(0.0,sin(v*26.0-u*31.0+warp*3.0)),8.0);
 float lamina=.5+.5*sin(v*11.0-u*13.0+warp);
 float tail=pow(max(0.0,1.0-v),.65);
 float erosion=smoothstep(.12,.4,field+tail*.3-(1.0-waveColor.a)*.28);
 float alpha=(.48+.28*lamina+.30*vein)*tail*erosion*waveColor.a;
 vec3 tint=waveColor.rgb*(.64+.36*lamina)+waveColor.rgb*vein*.28;
 fragColor=vec4(tint,alpha)*ColorModulator;
}
