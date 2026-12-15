import base64, math, random
random.seed(720)
W,H=1200,630
logo=base64.b64encode(open('fwlogo.png','rb').read()).decode()
F='font-family="Helvetica Neue, Helvetica, Arial, sans-serif"'
P='#b388ff'; B='#4cc3ff'
o=[f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
 '<defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#0a0a1f"/><stop offset=".55" stop-color="#151040"/><stop offset="1" stop-color="#0b2f5c"/></linearGradient>',
 f'<radialGradient id="gp"><stop offset="0" stop-color="{P}" stop-opacity=".45"/><stop offset="1" stop-color="{P}" stop-opacity="0"/></radialGradient>',
 f'<radialGradient id="gb"><stop offset="0" stop-color="{B}" stop-opacity=".40"/><stop offset="1" stop-color="{B}" stop-opacity="0"/></radialGradient></defs>',
 f'<rect width="{W}" height="{H}" fill="url(#bg)"/>',
 '<circle cx="840" cy="190" r="300" fill="url(#gp)"/>','<circle cx="1060" cy="470" r="300" fill="url(#gb)"/>']
cx,cy=930,320
def cluster(n,ax,ay,rx,ry):
    pts=[]
    while len(pts)<n:
        x=ax+random.uniform(-rx,rx); y=ay+random.uniform(-ry,ry)
        if math.hypot(x-cx,y-cy)>120 and 0<x<1190 and 30<y<600 and all(math.hypot(x-a,y-b)>34 for a,b in pts): pts.append((x,y))
    return pts
ip=cluster(16,830,170,190,140)   # I2P: upper left of the logo
cl=cluster(16,1050,470,160,140)  # clearnet: lower right
def mesh(pts,col,dash):
    for i,(x,y) in enumerate(pts):
        near=sorted(pts,key=lambda p:math.hypot(p[0]-x,p[1]-y))[1:4]
        for a,b in near:
            d=math.hypot(a-x,b-y); op=max(.12,.5-d/400)
            o.append(f'<line x1="{x:.0f}" y1="{y:.0f}" x2="{a:.0f}" y2="{b:.0f}" stroke="{col}" stroke-opacity="{op:.2f}" stroke-width="1.5"{dash}/>')
    for x,y in pts[:5]:
        o.append(f'<line x1="{x:.0f}" y1="{y:.0f}" x2="{cx}" y2="{cy}" stroke="{col}" stroke-opacity=".28" stroke-width="1.5"{dash}/>')
    for x,y in pts:
        r=random.choice([5,6,7,8])
        o.append(f'<circle cx="{x:.0f}" cy="{y:.0f}" r="{r}" fill="{col}"/>')
mesh(ip,P,' stroke-dasharray="5 5"')
mesh(cl,B,'')
# logo with halo
o.append(f'<circle cx="{cx}" cy="{cy}" r="96" fill="#0a0a1f" fill-opacity=".55" stroke="#ffffff" stroke-opacity=".35" stroke-width="2"/>')
o.append(f'<image href="data:image/png;base64,{logo}" xlink:href="data:image/png;base64,{logo}" x="{cx-160}" y="{cy-160}" width="320" height="320"/>')
# network labels
o.append(f'<text x="1060" y="90" {F} font-size="22" font-weight="700" fill="{P}" letter-spacing="4">I2P</text>')
o.append(f'<text x="1050" y="600" {F} font-size="22" font-weight="700" fill="{B}" letter-spacing="4" text-anchor="middle">CLEARNET</text>')
# left text block
o.append(f'<rect x="70" y="120" width="6" height="380" fill="{P}"/>')
o.append(f'<text x="100" y="165" {F} font-size="30" font-weight="700" fill="#c9b3ff" letter-spacing="6">FROSTWIRE DESKTOP</text>')
o.append(f'<text x="100" y="315" {F} font-size="168" font-weight="800" fill="#fff">7.2.0</text>')
o.append(f'<text x="100" y="385" {F} font-size="54" font-weight="800" fill="{B}">build 340</text>')
o.append(f'<text x="100" y="445" {F} font-size="30" fill="#ddd6f5">I2P built in. A network for every torrent.</text>')
o.append(f'<text x="100" y="490" {F} font-size="30" fill="#ddd6f5">A native downloader: no Python, no ffmpeg.</text>')
o.append('</svg>')
open('frostwire-7.2.0.svg','w').write('\n'.join(o))
