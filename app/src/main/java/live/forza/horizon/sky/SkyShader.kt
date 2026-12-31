package live.forza.horizon.sky

import org.intellij.lang.annotations.Language

/**
 * Puts the scene together. The land, clouds and moon are pictures (see Scene and SkyArt); this lights
 * them, and adds the sky, stars, aurora, water, fog and the drops on the glass.
 *
 * E   sun height (-0.5 night .. 0.75 noon), sx sun position left to right
 * cl  cloud, dark heavy cloud, fo fog, au aurora, sn snow on the ground, wet rain, fl lightning
 * day, dusk  from E, worked out on the CPU
 * lit  lights in windows and streets, dry  sand in place of water
 * HZ  the shoreline, as a part of the height from the top
 */
@Language("AGSL")
const val SKY_AGSL = """
uniform shader land,info,litL,litR,lamp,cl0,cl1,cl2,moon;
uniform float2 R;
uniform float T,E,sx,cl,dark,fo,au,fl,sn,day,dusk,phase,scroll,drift,wet,HZ,lit,dry;
uniform float2 tilt;
uniform float3 mo;              // moon: x, y, how much of it is up
const float2 LS=float2(1656.,761.), CS=float2(2560.,1024.);
float h1(float2 p){p=fract(p*float2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float ns(float2 p){float2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h1(i),h1(i+float2(1,0)),f.x),mix(h1(i+float2(0,1)),h1(i+float2(1,1)),f.x),f.y);}
float3 sunCol(){return mix(mix(float3(1.,.42,.16),float3(1.,.72,.42),smoothstep(-.03,.10,E)),float3(1.,.95,.86),smoothstep(.06,.40,E));}
float3 zen(){return mix(mix(float3(.0022,.0050,.0150),float3(.016,.034,.120),smoothstep(-.28,-.02,E)),float3(.045,.165,.52),day);}
float3 hor(){float3 n=mix(float3(.007,.014,.034),float3(.10,.11,.20),smoothstep(-.25,-.03,E));return mix(n,float3(.36,.56,.86),day)*(1.-dusk*.25)+dusk*float3(.52,.17,.035);}
float sq(float v){return v*v;}
float cover(){return smoothstep(.35,.95,cl);}
float3 grey(){return mix(float3(.012,.017,.026),float3(.40,.46,.54),day)*mix(1.,.45,dark)+dusk*float3(.10,.05,.03);}
// y: 0 at the shoreline, up is positive, in screen heights. x: 0 in the middle.
float3 sky(float x,float y,float2 su,float refl){
 float k=clamp(y/.42,0.,1.);
 float3 c=mix(hor(),zen(),pow(k,.50));
 float3 sc=sunCol();float ds=length(float2(x,y)-su);float up=smoothstep(-.10,.02,E);
 float veil=1.-cover()*.92;
 c+=sc*up*veil*(exp(-ds*5.)*.30*(1.-day*.40)+exp(-ds*16.)*.55);
 c+=dusk*veil*float3(.85,.26,.06)*exp(-abs(y)*9.)*exp(-abs(x-su.x)*2.6)*.8;
 c=mix(c,grey()*mix(1.12,.80,k),cover()*.80);
 float nt=1.-smoothstep(-.22,.0,E);
 if(nt>.01&&refl<.5){
  // Milky Way, then two sizes of stars
  float2 p=float2(x,y);float2 q=float2(p.x*.80+p.y*.60,-p.x*.60+p.y*.80);
  float mw=exp(-sq((q.y-.10-.03*ns(q*7.))/.075));float dst=ns(q*float2(9.,22.)+3.)*.6+ns(q*float2(24.,50.))*.4;
  c+=nt*veil*mw*float3(.017,.018,.027)*smoothstep(.15,.85,dst)*(1.-au*.7);
  for(int i=0;i<2;i++){float g=i==0?64.:150.;float2 s=p*g;float2 id=floor(s);float r=h1(id+float(i)*17.);float th=(i==0?.93:.90)-mw*.10;
   if(r>th){float2 f=fract(s)-.5-(float2(h1(id+3.1),h1(id+9.7))-.5)*.7;float b=pow(fract(r*91.7),5.)*1.6+.10;
    c+=nt*veil*smoothstep(0.,.10,y)*b*(i==0?.9:.45)*exp(-dot(f,f)*(i==0?420.:120.))*mix(float3(1.,.86,.72),float3(.78,.88,1.),fract(r*37.))*(.75+.25*sin(T*(1.5+3.*fract(r*13.))+r*400.));}}
 }
 if(au*nt>.01){
  float3 a=float3(0);
  for(int i=0;i<3;i++){float f=float(i);
   float w=ns(float2(x*2.1+f*7.3-T*.020,f*3.+T*.030));float w2=ns(float2(x*5.5+f*5.-T*.035,T*.05+f));
   float b=.150+f*.080+(w-.5)*.22+(w2-.5)*.045;float d=y-b;
   float bend=w2*1.6+w*2.;
   float ray=.50*ns(float2(x*30.+bend*5.+f*31.+T*.10,T*.16+f))+.50*ns(float2(x*95.+bend*14.+f*13.-T*.16,T*.30));
   ray=.30+1.05*ray*ray;
   float body=smoothstep(-.012,.010,d)*exp(-max(d,0.)*(17.-f*3.)*(1.25-.5*ray));
   float along=smoothstep(.10,.75,ns(float2(x*1.5+f*4.1+T*.018,f*9.+T*.022)));
   float t=clamp((d-.02)/.17,0.,1.);
   a+=(mix(float3(.05,.95,.36),float3(.50,.16,.85),t)*body*ray+float3(.55,.95,.55)*.35*smoothstep(-.012,.004,d)*exp(-max(d,0.)*75.)*ray)*along*(.135-f*.030);
  }
  c+=(a+float3(.003,.018,.012)*exp(-abs(y-.20)*6.))*au*nt*(1.-cover()*.9);
 }
 return c;}
float3 blend(float3 a,float3 b,float t){float A=a.b*(1.-t),B=b.b*t;return float3((a.rg*A+b.rg*B)/max(A+B,.001),A+B);}
float4 clouds(float2 uv){ // rgb: light from left, from right, cover
 float2 p=float2(mod(uv.x,CS.x),clamp(abs(uv.y),1.,CS.y-1.)); // on its side the phone sees higher than the picture: it goes on as a mirror
 float a=smoothstep(.02,.30,cl),b=smoothstep(.30,.62,cl),d=smoothstep(.60,.88,cl);
 float3 v=float3(0);
 if(b<1.)v=cl0.eval(p).rgb*float3(1.,1.,a);
 if(b>0.&&d<1.)v=blend(v,cl1.eval(p).rgb,b);
 if(d>0.)v=blend(v,cl2.eval(p).rgb,d);
 return float4(v,1.);}
float3 withClouds(float3 c,float x,float y,float2 su){
 float f=.688*(1.+.0);                                     // focal length in screen heights
 float az=atan(x+tilt.x*.012,f),el=atan(y,f);
 float2 uv=float2((az/2.0944+.5)*CS.x+drift,(1.-el/.8727)*CS.y);
 float4 v=clouds(uv);float a=max(0.,(v.b-.035)/.965);float full=smoothstep(.72,.95,cl);
 v.rg=mix(v.rg,mix(float2(.42),v.rg,smoothstep(.15,.95,v.b)),full);a=mix(a,1.,smoothstep(.80,.97,cl)*.94);
 if(a<=0.)return c;
 float side=smoothstep(-.13,.18,su.x);float L=mix(v.r,v.g,side);
 float3 sc=sunCol();float up=smoothstep(-.12,.10,E);float ds=length(float2(x,y)-su);
 float3 amb=mix(mix(float3(.0055,.0085,.016),float3(.055,.055,.095),smoothstep(-.25,-.03,E)),float3(.27,.33,.43),day);
 float3 lit=sc*L*up*mix(.62,1.02,day)*(1.+dusk*.5)+float3(.028,.036,.052)*v.g*(1.-up);
 lit+=sc*up*pow(1.-a,1.5)*exp(-ds*7.)*1.6;                 // bright edges in front of the sun
 float3 cc=amb*(.50+.60*mix(v.r,v.g,.5))+lit*mix(1.,.30,cover())*mix(1.,.45,dark);
 cc+=dusk*float3(.42,.13,.05)*L*exp(-y*5.)*(1.-cover());
 cc+=float3(.006,.05,.026)*au*(1.-up)*.25;
 cc+=fl*float3(.26,.30,.50)*sq(ns(float2(x*4.+3.,y*6.)))*1.5*(.15+v.r);
 cc=mix(hor()*mix(1.,.5,cover())+grey()*cover()*.5,cc,smoothstep(-.02,.13,y)*.75+.25);
 return mix(c,cc,a*mix(.92,1.,cover()));}
float3 discs(float3 c,float x,float y,float2 su){
 float3 sc=sunCol();float ds=length(float2(x,y)-su);float up=smoothstep(-.06,.0,E);
 c+=sc*up*(1.-cover())*(1.-fo)*smoothstep(.0235,.0205,ds)*7.;
 float nt=1.-smoothstep(-.20,-.02,E);float2 mp=(float2(x,y)-mo.xy)/.0295;float r=length(mp);
 if(nt>.01){float v=(1.-cover()*.96)*nt*mo.z;c+=float3(.045,.058,.085)*v*exp(-max(r-1.,0.)*.9)*(.35+.65*abs(cos(phase*3.1416)))*(1.-.6*abs(phase-.5)*0.);
  if(r<1.06){float z=sqrt(max(0.,1.-min(r,1.)*min(r,1.)));float an=phase*6.2832;float l=dot(float3(mp.x,mp.y,z),float3(sin(an),0.,-cos(an)));
   float3 m=moon.eval(float2(mp.x*.49+.5,.5-mp.y*.49)*384.).rgb;
   float3 s=pow(m,float3(1.6))*float3(1.12,1.06,.95)*smoothstep(-.03,.22,l);
   // the dark side only hides the stars; the sky in front of it stays
   float disc=smoothstep(1.04,.98,r)*v;c=mix(c,min(c,mix(hor(),zen(),.6)*1.05),disc*.30);c=mix(c,s+c*.25,disc*smoothstep(-.03,.10,l));}}
 return c;}
// light on the ground from the sky above it
float3 ground(float3 c,float2 px,float x,float2 su,float below){
 // the artwork is 1.15 screens wide, so it can move a little
 float s=LS.x/(R.x*1.10);float2 uv=float2(px.x*s+LS.x*.0455+tilt.x*9.,LS.y-52.+(px.y-HZ*R.y)*s+tilt.y*3.);
 if(uv.y<1.||uv.y>LS.y-1.)return c;
 float3 I=info.eval(uv).rgb;if(I.b<.004)return c;
 float3 al=land.eval(uv).rgb;al=al*al*.5;
 float3 L=litL.eval(uv).rgb,Q=litR.eval(uv).rgb;L=L*L*1.4;Q=Q*Q*1.4;
 float edge=mix(.86,.30,sn);float snow=sn>.01?smoothstep(edge,edge+.11,I.r+(ns(uv*.09)-.5)*.10)*smoothstep(0.,.15,sn):0.;
 al=mix(al*mix(1.,.55,wet),float3(.80,.84,.90),snow);
 float side=smoothstep(-.13,.18,su.x),hi=smoothstep(.03,.34,E),up=smoothstep(-.035,.05,E);
 float sun=mix(mix(L.r,Q.r,side),mix(L.g,Q.g,side),hi);
 float3 sc=sunCol();float open=1.-cover()*.93;
 float3 amb=mix(mix(float3(.012,.017,.030),float3(.09,.09,.15),smoothstep(-.25,-.03,E)),float3(.34,.42,.56),day)+cover()*day*float3(.10,.09,.05);
 float3 lt=sc*sun*up*open*mix(1.5,1.65,day)+amb*L.b*mix(1.,.75,dark);
 float nt=1.-smoothstep(-.22,-.02,E);
 lt+=float3(.060,.078,.115)*Q.g*nt*open*mo.z*(.25+.75*(1.-abs(phase*2.-1.)));
 lt+=float3(.006,.066,.034)*au*nt*open*(L.b*.5+Q.g*.25);
 lt+=fl*float3(.14,.17,.28)*(L.g*.8+.15);
 float3 g=al*lt;
 float3 hz=mix(hor(),grey(),cover()*.75)*.80;float d=I.g;
 g=mix(g,hz,(1.-exp(-d*mix(.42,.55,cover())))*mix(.55,.34,dusk)+fo*(1.-exp(-d*3.2))*.80);
 // windows and street lamps, stronger through less fog
 if(lit>.5){float3 w=lamp.eval(uv).rgb;g+=w*w*.85*max(smoothstep(.05,-.12,E),cover()*dark*.35)*(1.-fo*.45);}
 return mix(c,g,I.b);}
// sand in place of water
float3 sand(float x,float q,float2 su){
 float per=1./(q+.045);float2 p=float2(x*per*.55,per*.42);
 float big=ns(p*float2(1.1,2.2)+4.)*.6+ns(p*float2(2.7,5.)+9.)*.4;
 float rp=sin(p.y*58.+p.x*5.+big*7.+ns(p*float2(6.,9.))*3.)*smoothstep(.05,.30,q)*smoothstep(.25,.7,big);
 float gr=ns(p*float2(170.,210.))-.5;
 float3 al=float3(.50,.335,.182)*(1.+.16*(big-.5)+.10*gr);
 al=mix(al*mix(1.,.55,wet),float3(.80,.84,.90),smoothstep(.12,.62,sn*(.75+.5*big)));
 float up=smoothstep(-.035,.05,E),open=1.-cover()*.93,h=mix(.34,.60,smoothstep(.0,.40,E));
 float3 amb=mix(mix(float3(.012,.017,.030),float3(.09,.09,.15),smoothstep(-.25,-.03,E)),float3(.34,.42,.56),day)+cover()*day*float3(.10,.09,.05);
 float nt=1.-smoothstep(-.22,-.02,E);
 float3 lt=sunCol()*up*open*h*max(0.,1.+(big-.5)*mix(.8,.30,smoothstep(.0,.4,E))+rp*mix(.30,.10,smoothstep(.0,.4,E)))*1.5+amb*(.78+rp*.03)*mix(1.,.75,dark);
 lt+=float3(.060,.078,.115)*nt*open*mo.z*(.25+.75*(1.-abs(phase*2.-1.)))*.8+float3(.006,.066,.034)*au*nt*open*.6+fl*float3(.14,.17,.28)*.8;
 float3 hz=mix(hor(),grey(),cover()*.75)*.80;
 return mix(al*lt,hz,.12+fo*.55*exp(-q*3.));}
// xy: where to look instead, z: light on the rim
float3 drops(float2 p,float g,float t,float amount){
 float2 q=p*float2(g,g*.40);float col=floor(q.x);
 float run=h1(float2(col,3.7));q.y-=t*(run>.6?.10+.16*run:.004)+h1(float2(col,9.1))*7.;
 float2 id=floor(q),f=fract(q)-.5;float r=h1(id+g);
 if(r>amount)return float3(0);
 float2 d=(f-float2(h1(id+4.3)-.5,h1(id+8.9)-.5)*float2(.55,.40))*float2(1.,2.5);
 d.x+=.05*sin(d.y*5.+r*40.);
 float rad=.10+.15*h1(id+2.2);d.y*=d.y<0.?.72:1.;float l=length(d)/rad;
 if(l>1.)return float3(0);
 return float3(-d/g*(1.6+1.4*l*l),smoothstep(.55,1.,l)*(d.y<0.?.10:-.10)+smoothstep(.35,.0,length(d/rad-float2(-.32,-.38)))*.22);}
half4 main(float2 at){
 float2 px=at;float rim=0.;
 if(wet>.02){float2 p=at/R.y;float3 a=drops(p,34.,T,wet*.42),b=drops(p+.37,64.,T*.6,wet*.45);
  float3 k=abs(a.x)+abs(a.y)>0.?a:b;px+=k.xy*R.y*2.2;rim=k.z;}
 float x=(px.x-R.x*.5)/R.y,y=HZ-px.y/R.y+scroll*.05;
 float2 su=float2(sx,E*.40+.140*smoothstep(-.02,.07,E));
 bool w=y<dry*.007;float3 c;
 if(!w){
  c=sky(x,y,su,0.);c=discs(c,x,y,su);c=withClouds(c,x,y,su);
  c=ground(c,px-float2(0.,scroll*.05*R.y),x,su,0.);
}else if(dry>.5){
  c=sand(x,.007-y,su);c=ground(c,px-float2(0.,scroll*.05*R.y),x,su,0.);
 }else{
  float q=-y;float per=1./(q+.018);
  float2 wp=float2(x*per*.55,per*.42);
  float n=(ns(wp*float2(9.,26.)+float2(T*.25,T*.9))-.5)+(ns(wp*float2(23.,60.)-float2(T*.3,-T*1.3))-.5)*.55+(ns(float2(x*11.,q*260.-T*1.2))-.5)*.5;
  float rough=mix(.75,1.9,wet);
  float ry=q*.93+n*(.004+q*.085)*rough,rx=x+n*(.0015+q*.022)*rough;ry=max(ry,.0005);
  c=sky(rx,ry,su,1.);
  float nt=1.-smoothstep(-.20,-.02,E);float mr=length((float2(rx,ry)-mo.xy)*float2(1.,.42));c+=nt*mo.z*(1.-cover())*float3(.40,.44,.50)*smoothstep(.032,.004,mr)*.30*(.4+.6*(1.-abs(phase*2.-1.)));
  c=withClouds(c,rx,ry,su);
  c=ground(c,float2(rx*R.y+R.x*.5,(HZ-ry)*R.y),rx,su,1.);
  float fr=mix(.92,.40,smoothstep(0.,.34,q));
  float3 deep=mix(float3(.0010,.0028,.0060),float3(.010,.045,.085),day)+dusk*float3(.010,.006,.010);
  c=mix(deep,c,fr);
  float gl=ns(wp*float2(34.,120.)+float2(T*1.1,-T*1.7))*.6+ns(wp*float2(80.,210.)-float2(T*1.6,T*2.))*.4;
  c+=sunCol()*smoothstep(-.03,.03,E)*sq(1.-cover())*(1.-fo)*exp(-sq((x-su.x)/(.014+q*.11)))*(smoothstep(.50,.78,gl)*2.2+.16)*exp(-q*3.2);
  c+=(mix(hor(),grey(),cover())*.8-c)*smoothstep(.022,0.,q)*.35;
  c=ground(c,px-float2(0.,scroll*.05*R.y),x,su,0.);
 }
 if(fo>.01){
  float roll=ns(float2(x*2.2+T*.022,y*9.-T*.006))*.55+ns(float2(x*5.5-T*.030,y*20.+T*.01))*.30+ns(float2(x*13.+T*.05,y*44.))*.15;
  float low=exp(-sq((y-.035)/.055))*1.15+exp(-sq((y-.12)/.045))*.55*smoothstep(.35,.65,roll)+exp(-abs(y)*4.)*.35;
  float band=fo*clamp(low*(.45+.95*roll),0.,1.)+fo*fo*(.42+.25*roll)*smoothstep(.45,.0,abs(y-.05));
  c=mix(c,mix(grey(),hor(),.25)*mix(.92,1.22,roll),clamp(band,0.,.94));
 }
 c+=fl*float3(.004,.005,.009);
 // film-like curve
 float ex=mix(2.7,1.12,smoothstep(-.20,.10,E))*(1.-dusk*.12);c*=ex;c=(c*(2.51*c+.03))/(c*(2.43*c+.59)+.14);
 c=pow(clamp(c,0.,1.),float3(1./2.2));
 c+=rim*(.25+.75*dot(c,float3(.33)));
 c+=(h1(at+fract(T)*61.)-.5)/200.;
 return half4(half3(clamp(c,0.,1.)),1.);
}
"""
