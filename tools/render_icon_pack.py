#!/usr/bin/env python3
"""Render a curated subset of supplied .icon layer packs to Android PNG resources."""
from __future__ import annotations
import json, pathlib, re, subprocess, sys, tempfile, zipfile
import shutil
from PIL import Image, ImageDraw, ImageChops

ARCHIVE = pathlib.Path(sys.argv[1])
OUT = pathlib.Path(sys.argv[2])
SIZE = 384
MAGICK = shutil.which('magick') or shutil.which('convert')
ICONS = {
    "Apps": "Application Icons/Apps.icon",
    "App Store": "Application Icons/App Store.icon",
    "Books": "Application Icons/Books.icon",
    "Calculator": "Application Icons/Calculator.icon",
    "Calendar": "Application Icons/Calendar.icon",
    "Clock": "Application Icons/Clock.icon",
    "Contacts": "Application Icons/Contacts.icon",
    "Dictionary": "Application Icons/Dictionary.icon",
    "FaceTime": "Application Icons/FaceTime.icon",
    "Find My": "Application Icons/FindMy.icon",
    "Finder": "Application Icons/CoreServices/Finder.icon",
    "Font Book": "Application Icons/Font Book.icon",
    "Freeform": "Application Icons/Freeform.icon",
    "Games": "Application Icons/Games.icon",
    "Maps": "Application Icons/Maps.icon",
    "Mail": "Application Icons/Mail.icon",
    "Messages": "Application Icons/Messages.icon",
    "Music": "Application Icons/Music.icon",
    "News": "Application Icons/News.icon",
    "Notes": "Application Icons/Notes.icon",
    "Passwords": "Application Icons/Passwords.icon",
    "Phone": "Application Icons/Phone.icon",
    "Photo Booth": "Application Icons/Photo Booth.icon",
    "Photos": "Application Icons/Photos.icon",
    "Podcasts": "Application Icons/Podcasts.icon",
    "Preview": "Application Icons/Preview.icon",
    "QuickTime Player": "Application Icons/QuickTime Player.icon",
    "Reminders": "Application Icons/Reminders.icon",
    "Safari": "Application Icons/Safari.icon",
    "Shortcuts": "Application Icons/Shortcuts.icon",
    "Siri": "Application Icons/CoreServices/Siri.icon",
    "Stocks": "Application Icons/Stocks.icon",
    "System Settings": "Application Icons/System Settings.icon",
    "TextEdit": "Application Icons/TextEdit.icon",
    "Time Machine": "Application Icons/Time Machine.icon",
    "TV": "Application Icons/TV.icon",
    "Weather": "Application Icons/Weather.icon",
}

import re as _re, xml.etree.ElementTree as ET
import numpy as np

def _flatten_path(d):
    """Return list of subpaths (lists of points) in SVG user units; curves flattened."""
    toks=_re.findall(r'[MmLlHhVvCcSsQqTtZzAa]|-?\d*\.?\d+(?:[eE][-+]?\d+)?',d)
    subs=[]; cur=[]; i=0; x=y=sx=sy=0.0; cmd=None; lc=None
    def num():
        nonlocal i; v=float(toks[i]); i+=1; return v
    def bez(p0,p1,p2,p3,n=14):
        for k in range(1,n+1):
            t=k/n; u=1-t
            cur.append((u**3*p0[0]+3*u*u*t*p1[0]+3*u*t*t*p2[0]+t**3*p3[0],
                        u**3*p0[1]+3*u*u*t*p1[1]+3*u*t*t*p2[1]+t**3*p3[1]))
    while i<len(toks):
        if _re.match(r'[A-Za-z]',toks[i]): cmd=toks[i]; i+=1
        rel=cmd.islower(); c=cmd.upper()
        if c=='Z':
            if cur: subs.append(cur); cur=[]
            x,y=sx,sy; lc=None; continue
        if c=='M':
            if cur: subs.append(cur)
            nx,ny=num(),num()
            if rel: nx+=x; ny+=y
            x,y=nx,ny; sx,sy=x,y; cur=[(x,y)]; cmd='l' if rel else 'L'; lc=None
        elif c=='L':
            nx,ny=num(),num()
            if rel: nx+=x; ny+=y
            x,y=nx,ny; cur.append((x,y)); lc=None
        elif c=='H':
            nx=num(); x=nx+x if rel else nx; cur.append((x,y)); lc=None
        elif c=='V':
            ny=num(); y=ny+y if rel else ny; cur.append((x,y)); lc=None
        elif c=='C':
            v=[num() for _ in range(6)]
            if rel: v=[v[0]+x,v[1]+y,v[2]+x,v[3]+y,v[4]+x,v[5]+y]
            bez((x,y),(v[0],v[1]),(v[2],v[3]),(v[4],v[5])); lc=(v[2],v[3]); x,y=v[4],v[5]
        elif c=='S':
            v=[num() for _ in range(4)]
            if rel: v=[v[0]+x,v[1]+y,v[2]+x,v[3]+y]
            c1=(2*x-lc[0],2*y-lc[1]) if lc else (x,y)
            bez((x,y),c1,(v[0],v[1]),(v[2],v[3])); lc=(v[0],v[1]); x,y=v[2],v[3]
        elif c=='Q':
            v=[num() for _ in range(4)]
            if rel: v=[v[0]+x,v[1]+y,v[2]+x,v[3]+y]
            p0=(x,y); c1=(p0[0]+2/3*(v[0]-p0[0]),p0[1]+2/3*(v[1]-p0[1])); c2=(v[2]+2/3*(v[0]-v[2]),v[3]+2/3*(v[1]-v[3]))
            bez(p0,c1,c2,(v[2],v[3])); lc=None; x,y=v[2],v[3]
        elif c=='A':
            v=[num() for _ in range(7)]
            nx,ny=(v[5]+x,v[6]+y) if rel else (v[5],v[6]); cur.append((nx,ny)); x,y=nx,ny; lc=None
        else: i+=1
    if cur: subs.append(cur)
    return subs

def _color(v, grads):
    if not v or v=='none': return None
    m=_re.match(r'url\(#([^)]+)\)',v)
    if m: return grads.get(m.group(1),(128,128,128))
    if v.startswith('#'):
        h=v[1:]
        if len(h)==3: h=''.join(c*2 for c in h)
        return tuple(int(h[k:k+2],16) for k in (0,2,4))
    m=_re.match(r'rgb\(([^)]+)\)',v)
    if m: return tuple(int(float(t.strip('% '))) for t in m.group(1).split(',')[:3])
    named={'black':(0,0,0),'white':(255,255,255)}
    return named.get(v,(0,0,0))

def rasterize_svg(data, size):
    """Minimal SVG rasterizer (paths, circles, ellipses, rects, polygons; gradients -> first stop)."""
    root=ET.fromstring(_re.sub(rb'<!DOCTYPE[^>]*>',b'',data,flags=_re.S))
    strip=lambda t:t.split('}')[-1]
    vb=[float(v) for v in root.get('viewBox','0 0 1024 1024').replace(',',' ').split()]
    SS=2; N=size*SS; k=N/max(vb[2],vb[3])
    grads={}
    for el in root.iter():
        if strip(el.tag) in('linearGradient','radialGradient'):
            stops=[st for st in el if strip(st.tag)=='stop']
            if stops:
                st=stops[0]; col=st.get('stop-color') or _re.search(r'stop-color:([^;]+)',st.get('style',''))
                col=col if isinstance(col,str) or col is None else col.group(1)
                grads[el.get('id')]=_color(col,{}) or (128,128,128)
    out=Image.new('RGBA',(N,N),(0,0,0,0))
    def style(el,inh):
        st=dict(inh)
        for a in('fill','fill-opacity','opacity','fill-rule'):
            if el.get(a) is not None: st[a]=el.get(a)
        for m in _re.finditer(r'([\w-]+):\s*([^;]+)',el.get('style','')): st[m.group(1)]=m.group(2).strip()
        return st
    def walk(el,inh,inside_defs=False):
        tag=strip(el.tag)
        if tag in('defs','clipPath','mask','linearGradient','radialGradient','title'): return
        st=style(el,inh); subs=[]
        if tag=='path': subs=_flatten_path(el.get('d',''))
        elif tag=='circle' or tag=='ellipse':
            cx,cy=float(el.get('cx',0)),float(el.get('cy',0)); rx=float(el.get('r',el.get('rx',0))); ry=float(el.get('r',el.get('ry',0)))
            subs=[[(cx+rx*np.cos(t),cy+ry*np.sin(t)) for t in np.linspace(0,2*np.pi,64)]]
        elif tag=='rect':
            x,y,w,h=[float(el.get(a,0)) for a in('x','y','width','height')]; subs=[[(x,y),(x+w,y),(x+w,y+h),(x,y+h)]]
        elif tag=='polygon':
            nums=[float(n) for n in _re.findall(r'-?\d*\.?\d+',el.get('points',''))]; subs=[list(zip(nums[0::2],nums[1::2]))]
        if subs:
            col=_color(st.get('fill','black'),grads)
            if col is not None:
                mask=Image.new('L',(N,N),0)
                for sp in subs:
                    if len(sp)<3: continue
                    m=Image.new('L',(N,N),0)
                    ImageDraw.Draw(m).polygon([((px-vb[0])*k,(py-vb[1])*k) for px,py in sp],fill=255)
                    mask=ImageChops.logical_xor(mask.convert('1'),m.convert('1')).convert('L')
                op=float(st.get('fill-opacity',1))*float(st.get('opacity',1))
                if op<1: mask=mask.point(lambda v:round(v*op))
                layer=Image.new('RGBA',(N,N),col+(255,)); layer.putalpha(mask)
                out.alpha_composite(layer)
        for ch in el: walk(ch,st)
    walk(root,{})
    return out.resize((size,size),Image.Resampling.LANCZOS)

def safe_member(z, name):
    p = pathlib.PurePosixPath(name)
    if p.is_absolute() or '..' in p.parts:
        raise ValueError(f"unsafe archive member: {name}")
    return z.read(name)

def parse_color(s, default=(238,238,238,255)):
    if not isinstance(s, str): return default
    try:
        if s.startswith('gray:'):
            vals=[float(x) for x in s[5:].split(',')]
            g=round(max(0,min(1,vals[0]))*255)
            a=round(max(0,min(1,vals[1] if len(vals)>1 else 1))*255)
            return (g,g,g,a)
        if ':' in s:
            vals=[float(x) for x in s.split(':',1)[1].split(',')]
            if len(vals)>=3:
                vals += [1.0]*(4-len(vals))
                return tuple(round(max(0,min(1,v))*255) for v in vals[:4])
    except Exception: pass
    return default

def get_gradient(spec):
    if not isinstance(spec,dict): return ((230,230,230,255),(205,205,205,255))
    arr=spec.get('linear-gradient')
    if not arr and spec.get('fill-specializations'):
        for x in spec['fill-specializations']:
            if 'appearance' not in x and isinstance(x.get('value'),dict):
                arr=x['value'].get('linear-gradient');
                if arr: break
    if arr and len(arr)>=2: return parse_color(arr[0]),parse_color(arr[1])
    if 'solid' in spec: c=parse_color(spec['solid']); return c,c
    if 'automatic-gradient' in spec: return ((247,247,247,255),(218,218,218,255))
    return ((230,230,230,255),(205,205,205,255))

def gradient_icon(spec, size=SIZE):
    c1,c2=get_gradient(spec)
    base=Image.new('RGBA',(size,size))
    pix=base.load()
    for y in range(size):
        t=y/max(1,size-1)
        c=tuple(round(c1[i]*(1-t)+c2[i]*t) for i in range(4))
        for x in range(size): pix[x,y]=c
    # Supersampled rounded-rectangle mask approximates the native squircle.
    ss=4; mask=Image.new('L',(size*ss,size*ss),0)
    d=ImageDraw.Draw(mask); inset=2*ss; radius=round(size*.245*ss)
    d.rounded_rectangle((inset,inset,size*ss-inset-1,size*ss-inset-1),radius=radius,fill=255)
    mask=mask.resize((size,size),Image.Resampling.LANCZOS)
    base.putalpha(mask)
    return base

def default_specialized(value, base=None):
    if not isinstance(value, list): return base
    for item in value:
        if 'appearance' not in item:
            return item.get('value', base)
    return base

def layer_fill(layer):
    return default_specialized(layer.get('fill-specializations'), layer.get('fill'))

def layer_opacity(layer):
    value=default_specialized(layer.get('opacity-specializations'), layer.get('opacity',1.0))
    try: return max(0.0,min(1.0,float(value)))
    except Exception: return 1.0

def paint_mask(mask, spec):
    c1,c2=get_gradient(spec)
    paint=Image.new('RGBA',(SIZE,SIZE))
    px=paint.load()
    for y in range(SIZE):
        t=y/max(1,SIZE-1)
        c=tuple(round(c1[i]*(1-t)+c2[i]*t) for i in range(4))
        for x in range(SIZE): px[x,y]=c
    paint.putalpha(mask)
    return paint

def render_member(z, member, workdir, fill=None, opacity=1.0):
    data=safe_member(z,member)
    suffix=pathlib.PurePosixPath(member).suffix.lower()
    if suffix=='.svg':
        # Use a temporary SVG file and librsvg-backed ImageMagick rasterization.
        try: im=rasterize_svg(data,SIZE)
        except Exception as e:
            print('svg fail',member,e); return None
        if not isinstance(fill,dict):
            px=[p for p in im.getdata() if p[3]>200]
            if px and sum(1 for p in px if max(p[:3])<40)/len(px)>.9:
                fill={'solid':'srgb:1,1,1,1'}
        if isinstance(fill,dict):
            # Icon Composer fill metadata colors vector layers; the SVG itself is a mask.
            im=paint_mask(im.getchannel('A'),fill)
    elif suffix=='.png':
        try: im=Image.open(__import__('io').BytesIO(data)).convert('RGBA').resize((SIZE,SIZE),Image.Resampling.LANCZOS)
        except Exception: return None
    else: return None
    if im.size != (SIZE,SIZE): im=im.resize((SIZE,SIZE),Image.Resampling.LANCZOS)
    if opacity < 0.999:
        alpha=im.getchannel('A').point(lambda p: round(p*opacity))
        im.putalpha(alpha)
    return im

def place(im, pos):
    """Apply Icon Composer scale/translation (1024-pt space) to a SIZE x SIZE layer."""
    pos=pos or {}
    scale=pos.get('scale'); trans=pos.get('translation-in-points') or [0,0]
    if not isinstance(scale,(int,float)) or scale<=0: scale=1.0
    if abs(scale-1.0)<0.001 and not any(trans): return im
    w=max(1,round(SIZE*scale))
    r=im.resize((w,w),Image.Resampling.LANCZOS)
    out=Image.new('RGBA',(SIZE,SIZE),(0,0,0,0))
    out.alpha_composite(r,(0,0)) if False else out.paste(r,(round((SIZE-w)/2+float(trans[0])*SIZE/1024),round((SIZE-w)/2+float(trans[1])*SIZE/1024)),r)
    return out

def blend(canvas, im, mode):
    if mode not in ('multiply','plus-lighter'):
        canvas.alpha_composite(im); return canvas
    a=im.getchannel('A'); ca=canvas.getchannel('A')
    base=canvas.convert('RGB')
    if mode=='plus-lighter':
        top=Image.composite(im.convert('RGB'),Image.new('RGB',im.size,(0,0,0)),a)
        out=ImageChops.add(base,top)
    else:
        top=Image.composite(im.convert('RGB'),Image.new('RGB',im.size,(255,255,255)),a)
        out=ImageChops.multiply(base,top)
    out=out.convert('RGBA'); out.putalpha(ca)
    return out

def slug(name):
    return re.sub(r'[^a-z0-9]+','_',name.lower()).strip('_')

def main():
    OUT.mkdir(parents=True,exist_ok=True)
    prefix='macOS27-system-icons-main/'
    with zipfile.ZipFile(ARCHIVE) as z:
        znames=set(z.namelist())
        for label, rel in ICONS.items():
            root=prefix+rel+'/'
            meta=root+'icon.json'
            if meta not in znames:
                print(f'skip {label}: no icon.json'); continue
            config=json.loads(safe_member(z,meta))
            canvas=gradient_icon(config.get('fill'))
            with tempfile.TemporaryDirectory(prefix='macicon-') as td:
                workdir=pathlib.Path(td)
                for group in reversed(config.get('groups',[])):
                    if group.get('hidden'): continue
                    for layer in group.get('layers',[]):
                        image_name=layer.get('image-name')
                        if not image_name: continue
                        member=root+'Assets/'+image_name
                        if member not in znames: continue
                        opacity=layer_opacity(layer)
                        if opacity <= 0: continue
                        im=render_member(z,member,workdir,layer_fill(layer),opacity)
                        if im is None: continue
                        im=place(im,layer.get('position'))
                        im=place(im,group.get('position'))
                        mode=layer.get('blend-mode') or group.get('blend-mode') or 'normal'
                        canvas=blend(canvas,im,mode)
            # Keep every layer inside the same soft squircle used by the base tile.
            ss=4; clip=Image.new('L',(SIZE*ss,SIZE*ss),0)
            ImageDraw.Draw(clip).rounded_rectangle((2*ss,2*ss,SIZE*ss-2*ss-1,SIZE*ss-2*ss-1),radius=round(SIZE*.245*ss),fill=255)
            clip=clip.resize((SIZE,SIZE),Image.Resampling.LANCZOS)
            a=Image.eval(clip,lambda x:x)
            canvas.putalpha(Image.frombytes('L',canvas.size,bytes((int(x*y/255) for x,y in zip(canvas.getchannel('A').tobytes(),a.tobytes())))))
            dst=OUT/f'mac_{slug(label)}.png'
            canvas.resize((256,256),Image.Resampling.LANCZOS).save(dst,optimize=True)
            print(f'{label}: {dst.stat().st_size} bytes')
        readme='macOS27-system-icons-main/README.md'
        if readme in znames:
            attribution=OUT.parent.parent/'assets'/'ICON-PACK-ATTRIBUTION.md'
            attribution.parent.mkdir(parents=True,exist_ok=True)
            attribution.write_bytes(safe_member(z,readme))
    print(f'generated {len(list(OUT.glob("mac_*.png")))} icons')

if __name__=='__main__': main()
