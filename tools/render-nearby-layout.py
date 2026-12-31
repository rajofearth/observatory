#!/usr/bin/env python3
"""Static design review only; not an Android screenshot or benchmark trace."""
from PIL import Image, ImageDraw, ImageFont
from pathlib import Path
import os
W,H=1600,1720
out=Image.new("RGB",(W,H),'#e6ebe8');d=ImageDraw.Draw(out)
reg='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf';bold='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
def txt(x,y,s,size=26,color='#202723',weight=False):
    d.text((x,y),s,font=ImageFont.truetype(bold if weight else reg,size),fill=color)
def wrap(x,y,s,limit,size,color):
    f=ImageFont.truetype(reg,size);line=''
    for word in s.split():
        test=(line+' '+word).strip()
        if d.textlength(test,font=f)>limit:
            txt(x,y,line,size,color);y+=size+8;line=word
        else:line=test
    if line:txt(x,y,line,size,color)
    return y+size+8
def box(x,y,w,h,fill,r=28,outline=None):d.rounded_rectangle((x,y,x+w,y+h),r,fill=fill,outline=outline,width=2)
def bar(x,y,w,ratio,track,fill):
    box(x,y,w,14,track,7);box(x,y,max(10,int(w*ratio)),14,fill,7)
def button(x,y,w,s,fill,fg):
    box(x,y,w,78,fill,39);f=ImageFont.truetype(reg,26);txt(x+(w-d.textlength(s,font=f))/2,y+22,s,26,fg)
def page(x,y,dark,tab):
    bg='#111614' if dark else '#f5f6f4';paper='#1d2521' if dark else '#ffffff';ink='#e9f0eb' if dark else '#202723';muted='#a6b4aa' if dark else '#5c6961';green='#8cdbb4' if dark else '#12604c';soft='#2b4035' if dark else '#e4efe8';line='#35413a' if dark else '#e4e9e5'
    box(x,y,720,1500,bg,34)
    txt(x+30,y+24,'19:04',22,ink);txt(x+560,y+24,'●  ▬  62%',22,ink)
    txt(x+35,y+103,'‹  Observatory',26,green);txt(x+35,y+170,'Nearby share',48,ink)
    txt(x+35,y+240,'Receiving from computer' if tab=='Receive' else 'Files ready · keep this screen open',24,muted)
    box(x+35,y+294,650,80,paper,40,line)
    if tab=='Receive': box(x+36,y+295,325,78,soft,38)
    else: box(x+360,y+295,324,78,soft,38)
    d.line((x+360,y+295,x+360,y+372),fill=line,width=2)
    txt(x+153,y+318,"Receive",26,ink if tab=='Receive' else muted);txt(x+494,y+318,"Send",26,ink if tab=='Send' else muted)
    return bg,paper,ink,muted,green,soft,line
txt(55,34,'Observatory • Nearby sharing',44,'#20342b');txt(57,92,'STATIC LAYOUT PREVIEW  /  synthetic progress values, not live transfer telemetry',24,'#52695f')
# receive
x,y=45,156
bg,paper,ink,muted,green,soft,line=page(x,y,False,'Receive')
box(x+35,y+408,650,480,paper,28)
txt(x+63,y+435,'Receiving file 2 of 3',27,muted);txt(x+63,y+486,'terrain-cache.bin',34,ink)
txt(x+63,y+550,'42.0 MB / 100.0 MB',28,ink);bar(x+63,y+606,594,.42,line,green)
txt(x+63,y+650,'8.5 MB/s  ·  ~8s left',26,green)
txt(x+63,y+716,'Overall progress',24,muted);txt(x+63,y+753,'52.0 MB / 120.0 MB',28,ink);bar(x+63,y+805,594,52/120,line,green)
button(x+35,y+916,650,'Pause transfer',soft,green)
box(x+35,y+1017,650,120,paper)
txt(x+63,y+1041,'Save to',24,muted);txt(x+63,y+1080,'Downloads / Observatory-saves',25,ink)
wrap(x+35,y+1170,'Transfer progress reflects verified payload bytes. Pausing keeps encrypted chunks for retry.',650,23,muted)
# send
x=835
bg,paper,ink,muted,green,soft,line=page(x,y,True,'Send')
box(x+35,y+408,650,895,paper,28)
txt(x+63,y+440,'3 files to Computer',33,ink)
txt(x+63,y+495,'52.0 MB / 120.0 MB sent',25,muted)
bar(x+63,y+545,594,52/120,line,green)
txt(x+63,y+580,'8.5 MB/s  ·  ~8s left',25,green)
def row(yy,name,detail,ratio,status,color):
    d.line((x+63,y+yy,x+657,y+yy),fill=line,width=2)
    txt(x+63,y+yy+28,name,30,ink);txt(x+63,y+yy+78,detail,25,muted)
    bar(x+63,y+yy+130,594,ratio,line,green)
    f=ImageFont.truetype(reg,23);ww=int(d.textlength(status,font=f))+42
    box(x+63,y+yy+168,ww,49,soft,24);txt(x+84,y+yy+179,status,23,color)
row(642,'notes.pdf','10.0 MB / 10.0 MB sent',1,'Delivered · signed receipt',green)
row(880,'terrain-cache.bin','42.0 MB / 100.0 MB sent',.42,'Sending',green)
# third minimal visible portion within bottom card
d.line((x+63,y+1118,x+657,y+1118),fill=line,width=2);txt(x+63,y+1142,'preview.png',30,ink);txt(x+63,y+1188,'0 B / 10.0 MB sent',25,muted);bar(x+63,y+1230,594,0,line,green)
txt(x+35,y+1340,'Delivered only after the signed receipt.',23,muted)
out.save(Path(__file__).resolve().parents[1]/'docs/nearby/nearby-progress-layout-preview.png')
