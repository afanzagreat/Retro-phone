import numpy as np, math, cv2, sys
from PIL import Image, ImageDraw, ImageFilter
from hourglass_art import half_width, CX, CY, GLASS_END, W, H
o='out_hg/'
p=float(sys.argv[1]) if len(sys.argv)>1 else 0.35
tilt=float(sys.argv[2]) if len(sys.argv)>2 else 0.0
# cumulative area from neck
A=np.arange(0,int(GLASS_END)+1,1.0); w=half_width(A); cum=np.concatenate([[0],np.cumsum(2*w[:-1])])
total=cum[-1]; V=0.62*total
def level_top(vol):  # distance from neck where area from neck = vol
    return float(np.interp(vol,cum,A))
def level_bottom(vol): # from the far end back toward the neck
    rev=total-cum
    return float(np.interp(-vol,-rev,A))
bs=Image.open('out_clock/black_steel.png').convert('RGB')
img=Image.new('RGB',(W,H)); img.paste(bs,(0,0)); img.paste(bs,(0,512)); img.paste(bs,(512,0)); img.paste(bs,(512,512)); img.paste(bs,(0,1024)); img.paste(bs,(512,1024))
img=img.convert('RGBA')
img.alpha_composite(Image.open(o+'hg_back.png'))
sand=Image.new('L',(W,H),0); d=ImageDraw.Draw(sand)
def bulb_poly(sign):
    pts=[(CX+half_width(a_),CY+sign*a_) for a_ in np.arange(0,GLASS_END,2)]
    pts+= [(CX-half_width(a_),CY+sign*a_) for a_ in np.arange(GLASS_END,0,-2)]
    return pts
top=Image.new('L',(W,H),0); ImageDraw.Draw(top).polygon(bulb_poly(-1),fill=255)
bot=Image.new('L',(W,H),0); ImageDraw.Draw(bot).polygon(bulb_poly(1),fill=255)
st=level_top((1-p)*V); ys=CY-st
fill=Image.new('L',(W,H),0); fd=ImageDraw.Draw(fill)
dip=min(26, st*0.4)
fd.polygon([(-2000,ys),(CX-80,ys),(CX,ys+dip),(CX+80,ys),(2000,ys),(2000,CY+5),(-2000,CY+5)],fill=255)
fill=fill.rotate(tilt,center=(CX,ys))
topS=np.minimum(np.asarray(fill),np.asarray(top))
sb=level_bottom(p*V); yb=CY+sb
mound=min(40,(GLASS_END-sb)*0.5)
wb=half_width(np.array([sb]))[0]
fill2=Image.new('L',(W,H),0); fd2=ImageDraw.Draw(fill2)
fd2.polygon([(-2000,yb+mound/2),(CX-wb,yb+mound/2),(CX,yb-mound/2),(CX+wb,yb+mound/2),(2000,yb+mound/2),(2000,2000),(-2000,2000)],fill=255)
fill2=fill2.rotate(tilt,center=(CX,yb))
botS=np.minimum(np.asarray(fill2),np.asarray(bot)) if p>0 else np.zeros((H,W))
m=np.maximum(topS,botS).astype(np.float32)/255
# stream
if 0<p<1:
    sm=np.zeros((H,W),np.float32); cv2.line(sm,(CX,CY),(CX,int(yb-mound/2)),1.0,3); m=np.maximum(m,sm)
yy=np.mgrid[0:H,0:W][0]
col=np.stack([np.ones_like(m)*1.0, 0.45+0.15*(1-yy/H), np.ones_like(m)*0.08],-1)
grain=np.asarray(Image.open(o+'sand_grain.png').convert('RGBA')).astype(np.float32)/255
gt=np.tile(grain,(H//128+1,W//128+1,1))[:H,:W]
col=col*(1-gt[...,3:]*0.6)+gt[...,:3]*gt[...,3:]*0.6
glow=cv2.GaussianBlur(m,(0,0),14)
base=np.asarray(img).astype(np.float32)/255
base[...,:3]=np.clip(base[...,:3]+glow[...,None]*np.array([0.9,0.3,0.03])*0.9,0,1)
base[...,:3]=base[...,:3]*(1-m[...,None])+col*m[...,None]
img=Image.fromarray((base*255).astype(np.uint8))
img.alpha_composite(Image.open(o+'hg_glass.png')); img.alpha_composite(Image.open(o+'hg_frame.png'))
img.convert('RGB').save(f'/tmp/hg_{p}_{tilt}.png')
