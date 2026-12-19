#pragma once
namespace valley {
inline constexpr char vertex[] = R"(#version 330 core
        layout(location=0) in vec3 position;
        layout(location=1) in vec4 attributes;
        uniform vec3 origin;
        uniform vec4 rotation,angles;
        uniform float seconds;
        out vec3 tex;
        flat out int material;
        out float fog;
        void main(){
            tex=attributes.xyw;
            material=int(attributes.z);
            vec3 p=position;
            if(material==8){
                p.y=mod(p.y+seconds*.18,3.5);
                p.x+=sin(seconds+p.z)*.23;
                tex.z=.6+.4*sin(3.*seconds+p.x*6.);
            }
            p=p*.65-vec3(0,1.52,0)-origin;
            fog=smoothstep(7.,16.,length(p));
            vec3 q=-rotation.xyz;
            vec3 v=p+2.*cross(q,cross(q,p)+rotation.w*p);
            float w=-v.z;
            vec2 xy=(2.*v.xy-w*(angles.zw+angles.xy))/(angles.zw-angles.xy);
            const float n=.045, f=48.;
            gl_Position=vec4(xy,((f+n)*w-2.*f*n)/(f-n),w);
            gl_PointSize=clamp(28./max(w,.1),2.,15.);
        })";
inline constexpr char fragment[] = R"(#version 330 core
        uniform sampler2DArray atlas;
        uniform sampler2D panel;
        uniform float seconds;
        in vec3 tex;
        flat in int material;
        in float fog;
        out vec4 pixel;
        void main(){
            vec2 uv=tex.xy;
            if(material==6) uv+=vec2(seconds*.07,seconds*.024);
            // Evaluate derivatives before selecting a texture at primitive edges.
            vec2 dx=dFdx(tex.xy), dy=dFdy(tex.xy);
            vec4 c=material==9 ? textureLod(panel,uv,0.) :
                textureGrad(atlas,vec3(uv,float(material)),dx,dy);
            if(material==5 && c.a<.48) discard;
            if(material==8) c.a=tex.z;
            pixel=vec4(mix(c.rgb*tex.z,vec3(.60,.80,.91),fog),c.a);
        })";
}
