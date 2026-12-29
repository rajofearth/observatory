#include "journal_codec.h"
static int digit(uint8_t c){if(c>='0'&&c<='9')return c-'0';if(c>='a'&&c<='f')return c-'a'+10;return -1;}
int obs_decode_hex(const uint8_t *line,size_t n,uint8_t *out,size_t cap,size_t *written){
 if(!line||!out||!written||!n||n>=OBS_MAX_HEX||(n&1)||n/2>cap)return 0;
 for(size_t i=0;i<n;i+=2){int a=digit(line[i]),b=digit(line[i+1]);if(a<0||b<0)return 0;out[i/2]=(uint8_t)(a*16+b);}
 *written=n/2;return 1;
}
int obs_valid_day_ascii(const wchar_t *d){if(!d||wcslen(d)!=10)return 0;for(size_t i=0;i<10;i++){if(i==4||i==7){if(d[i]!=L'-')return 0;}else if(d[i]<L'0'||d[i]>L'9')return 0;}return 1;}
int obs_plain_json_record(const uint8_t *p,size_t n){if(!p||n<2||n>OBS_MAX_PLAIN||p[0]!='{'||p[n-1]!='}')return 0;for(size_t i=0;i<n;i++)if(p[i]<0x20||p[i]==0x7f)return 0;return 1;}
