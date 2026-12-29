#pragma once
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <dwmapi.h>
#include <dwrite.h>
#include <uxtheme.h>
#include <algorithm>
#include <cmath>
#include <string>
namespace obs {
struct WindowsDesign {
 std::wstring ui=L"Segoe UI",icons=L"Segoe MDL2 Assets";
 bool highContrast=false;DWORD accent=0xff6dc9ef;
 bool variable=false,fluent=false;
 static bool installed(IDWriteFontCollection*c,const wchar_t*family){UINT32 i=0;BOOL yes=FALSE;return SUCCEEDED(c->FindFamilyName(family,&i,&yes))&&yes;}
 void init(){IDWriteFactory*f=nullptr;HRESULT hr=DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED,__uuidof(IDWriteFactory),reinterpret_cast<IUnknown**>(&f));if(SUCCEEDED(hr)&&f){IDWriteFontCollection*c=nullptr;if(SUCCEEDED(f->GetSystemFontCollection(&c,FALSE))&&c){if(installed(c,L"Segoe UI Variable")){ui=L"Segoe UI Variable";variable=true;}else if(installed(c,L"Segoe UI Variable Text")){ui=L"Segoe UI Variable Text";variable=true;}if(installed(c,L"Segoe Fluent Icons")){icons=L"Segoe Fluent Icons";fluent=true;}c->Release();}f->Release();}refresh();}
 void refresh(){HIGHCONTRASTW h{};h.cbSize=sizeof(h);highContrast=SystemParametersInfoW(SPI_GETHIGHCONTRAST,sizeof(h),&h,0)&&(h.dwFlags&HCF_HIGHCONTRASTON);BOOL opaque=FALSE;DWORD col;if(SUCCEEDED(DwmGetColorizationColor(&col,&opaque)))accent=col;}
 void themeWindow(HWND hwnd,bool light){BOOL dark=!light&&!highContrast;DwmSetWindowAttribute(hwnd,20,&dark,sizeof(dark));}
 static double linear(unsigned c){double x=c/255.;return x<=.04045?x/12.92:pow((x+.055)/1.055,2.4);}
 static double luminance(unsigned rgb){return .2126*linear((rgb>>16)&255)+.7152*linear((rgb>>8)&255)+.0722*linear(rgb&255);}
 static double contrast(unsigned a,unsigned b){auto x=luminance(a),y=luminance(b);return (std::max(x,y)+.05)/(std::min(x,y)+.05);}
 unsigned accentFor(unsigned bg,bool light)const{unsigned c=accent&0xffffff;if(contrast(c,bg)>=4.5)return c;return light?0x005a9e:0x6dc9ef;}
 static unsigned fromCOLORREF(COLORREF c){return (GetRValue(c)<<16)|(GetGValue(c)<<8)|GetBValue(c);}
};
}
