package live.forza.horizon.sky

import org.intellij.lang.annotations.Language

/**
 * The whole sky in one shader: gradient, sun, moon, stars, aurora, clouds, fog, hills and water.
 *
 * E  sun height (-0.5 night .. 0.9 noon)   sx  sun position left to right
 * cl cloud, fo fog, au aurora, sn snow on the hills, fl lightning flash (all 0..1)
 * par vertical shift while scrolling, day/dusk derived from E on the CPU
 */
@Language("AGSL")
const val SKY_AGSL = """
uniform float2 R;
uniform float T,E,sx,cl,fo,au,fl,sn,par,day,dusk;
uniform float2 wd;
float h1(float2 p){p=fract(p*float2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float ns(float2 p){float2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h1(i),h1(i+float2(1,0)),f.x),mix(h1(i+float2(0,1)),h1(i+float2(1,1)),f.x),f.y);}
float fbm(float2 p,float o){float a=.5,s=0.,w=0.;for(int i=0;i<5;i++){if(float(i)>=o)break;s+=a*ns(p);w+=a;a*=.5;p=float2x2(1.6,1.2,-1.2,1.6)*p+7.3;}return s/w;}
const float hz = .425;
float3 hor(){return mix(mix(float3(.055,.10,.20),float3(.42,.66,.90),day),float3(.96,.50,.34),dusk*.75);}
float3 base(float h){float k=smoothstep(hz-.02,1.02,h);float3 z=mix(mix(float3(.012,.022,.065),float3(.045,.24,.62),day),float3(.13,.15,.40),dusk*.6);
 float3 c=mix(hor(),z,pow(k,.62));float3 g=mix(float3(.05,.065,.10),float3(.36,.43,.52),day)*mix(1.15,.75,k);return mix(c,g+dusk*float3(.10,.03,.02),smoothstep(.3,1.,cl)*.82);}
float3 scene(float2 px,float soft){
 float h=1.-px.y/R.y+par;float x=(px.x-R.x*.5)/R.y;bool w=h<hz;float y=h,o=soft>0.?2.:5.;
 if(w){float q=hz-h;float rp=(ns(float2(x*9.,q*110.-T*.9))-.5)*(.012+q*.06);y=hz+q*.85+rp;x+=rp*.7;o=2.;}
 float s=w?.012:mix(.0012,.02,soft);
 float3 c=base(y);float2 su=float2(sx,hz+E*.62);
 float ds=length(float2(x,y)-su);float3 sc=mix(float3(1.,.93,.78),float3(1.,.58,.30),dusk);float vis=(1.-smoothstep(.35,.95,cl)*.93)*smoothstep(-.12,.02,E);
 c+=sc*vis*(exp(-ds*6.)*.42+exp(-ds*22.)*(w?.12:.45)+smoothstep(.034+s,.028-s*.5,ds)*(w?.06:1.1));
 float nt=1.-smoothstep(-.2,.02,E);
 if(soft<.5&&!w&&nt>0.){float2 g=float2(x,y)*70.;float2 id=floor(g);float r=h1(id);if(r>.91){float2 f=fract(g)-.5-(float2(h1(id+3.),h1(id+9.))-.5)*.6;c+=nt*(1.-cl*.75)*smoothstep(.10,.0,length(f))*(.35+.65*fract(r*77.))*(.7+.3*sin(T*2.+r*400.));}}
 float2 mn=float2(x,y)-float2(.13,.86);float md=length(mn);c+=nt*(1.-au*.8)*(1.-smoothstep(.3,.9,cl)*.8)*(float3(.95,.96,1.)*smoothstep(.024+s,.021-s*.5,md)*smoothstep(.012-s,.018+s,length(mn-float2(.011,.008)))+float3(.25,.32,.5)*exp(-md*14.)*.4);
 if(au*nt>.01){for(int i=0;i<3;i++){float f=float(i);float xx=x+.06*sin(y*5.+T*.17+f);float b=.60+f*.085+.10*(ns(float2(xx*2.6+f*9.,T*.05+f))-.5)*2.;float d=y-b;
   float ray=.45+.55*ns(float2(xx*mix(26.,9.,soft)+f*31.+T*.12,T*.22));float a=smoothstep(-.018-s,.012+s,d)*exp(-max(d,0.)*(8.-f*1.3))*ray;
   float3 ac=mix(float3(.12,.95,.55),float3(.45,.25,.95),smoothstep(.03,.28,d));c+=ac*a*au*nt*(.62-f*.12);}
  c+=float3(.02,.16,.10)*au*nt*exp(-abs(y-.62)*5.);}
 float pr=1./(max(y-hz,0.)*1.5+.20);float2 q=float2(x*pr*1.25,pr*1.5);q+=wd*T*.012;q.y+=T*.006;
 float n=fbm(q*1.7,o);float cv=mix(.80,.18,cl);float d=smoothstep(cv,cv+.38,n);
 if(d>.002){float n2=ns((q+float2(su.x-x,.35)*.22)*3.4);float li=clamp(.62+(n2-.5)*-.9-(n-.5)*.5,0.,1.);
  float3 lo=mix(float3(.035,.05,.085),float3(.34,.40,.49),day),hi=mix(float3(.13,.17,.26),float3(.93,.95,.98),day);hi=mix(hi,float3(1.,.66,.48),dusk*.75);hi=mix(hi,lo*1.5,smoothstep(.65,1.,cl)*.75);
  float3 cc=mix(lo,hi,li);cc+=sc*vis*exp(-ds*5.)*.25+float3(.03,.25,.16)*au*nt*.5;cc+=fl*float3(.55,.6,.85)*(.4+n);c=mix(c,cc,d*mix(.75,.96,cl)*smoothstep(hz-.02,hz+.10,y));}
 c+=fl*float3(.10,.11,.17);
 float3 hc=mix(hor(),base(hz+.06),.5);
 for(int i=0;i<3;i++){float f=float(i);float r;if(i==0)r=hz+.020+.062*fbm(float2(x*5.+3.,1.),4.);else if(i==1){float a=abs(x-.085);r=hz+.128-.74*sqrt(a*a+.0011)+.008*ns(float2(x*38.,4.))*smoothstep(0.,.05,a);r=max(r,hz+.012+.022*fbm(float2(x*8.,8.),3.));}else r=hz+.004+.016*fbm(float2(x*13.+5.,2.),3.);
  float m=smoothstep(s,-s,y-r);if(m>0.){float3 mc=mix(hc*.62,mix(float3(.012,.018,.035),float3(.07,.11,.17),day),.25+f*.3);
   float cap=sn*smoothstep(.0,.05,y-hz-.012+(fbm(float2(x*26.,y*34.),4.)-.5)*.09)*(.55+.45*smoothstep(-.02,.03,(x-.085)*(f==1.?1.:0.)+.01));mc=mix(mc,mix(float3(.20,.26,.38),float3(.86,.90,.96),day),cap*.8);c=mix(c,mc,m);}}
 if(w)c=c*mix(.80,.50,smoothstep(0.,.4,hz-h))+float3(.004,.010,.020);
 float fg=fo*(.55*exp(-abs(y-hz)*7.)+.42*smoothstep(.2,.85,fbm(float2(x*2.+T*.03*wd.x,y*3.-T*.01),2.)+.25*fo));
 c=mix(c,mix(float3(.10,.125,.17),float3(.60,.66,.72),day)+dusk*float3(.12,.03,0.),clamp(fg,0.,.92));
 return c;}
half4 main(float2 px){
 float3 c=scene(px,0.);c=c/(1.+max(c-.8,0.)*.6);
 c*=1.-.22*smoothstep(.62,1.,1.-px.y/R.y)*day;
 c+=(h1(px+fract(T))-.5)/160.;
 return half4(half3(clamp(c,0.,1.)),1.);
}
"""
