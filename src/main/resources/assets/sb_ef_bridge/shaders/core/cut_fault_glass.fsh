#version 150
in vec2 faultUV;
in vec4 faultColor;
uniform vec4 ColorModulator;
uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform float Refract;
uniform vec2 SceneSize;
uniform float CutTime;
uniform vec3 RefractionStrength;
out vec4 fragColor;

void main() {
    int style = clamp(int(floor((faultUV.x + 0.01) / 4.0)), 0, 2);
    float across = clamp(faultUV.x - float(style)*4.0 - 1.0, -1.0, 1.0);
    float along = faultUV.y;
    // Integer cycles per 4096-tick phase avoid long-world float jitter.
    float filaments = 0.87 + 0.09*sin(along*41.0-CutTime*0.638136008)
                            + 0.04*sin(along*87.0-CutTime*1.079922475);
    vec4 material = faultColor * ColorModulator;
    material.rgb *= filaments;
    if (Refract > 0.5) {
        vec2 uv = gl_FragCoord.xy / SceneSize;
        vec2 normal = normalize(vec2(dFdx(across),dFdy(across)) + vec2(0.00001));
        float mask = clamp(material.a*3.0, 0.0, 1.0);
        float split = across / sqrt(across*across+0.08);
        float pixels = RefractionStrength[style] * mask * split * filaments;
        // Reference-height scaling preserves apparent displacement across resolutions.
        vec2 offset = normal*pixels/vec2(SceneSize.x/SceneSize.y,1.0)/1080.0;
        vec2 displaced = clamp(uv+offset,vec2(0.5)/SceneSize,vec2(1.0)-vec2(0.5)/SceneSize);
        if (texture(SceneDepth,displaced).r+0.00001 < gl_FragCoord.z) displaced=uv;
        material.rgb = mix(texture(SceneColor,displaced).rgb,material.rgb,0.10);
        material.a = min(0.58,material.a*2.6);
    }
    fragColor = material;
}
