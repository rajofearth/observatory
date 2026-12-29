#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <bcrypt.h>
#include <ncrypt.h>
#include <dpapi.h>
#include "crypto.hpp"
#include <algorithm>
#include <cstring>
#include <stdexcept>
#include <limits>
namespace obsrelay {
namespace {
void ck(bool b){if(!b)throw std::runtime_error("native_crypto_failure");}
void nt(NTSTATUS s){ck(s>=0);}void nc(SECURITY_STATUS s){ck(s==ERROR_SUCCESS);}
ULONG len(size_t n){ck(n<=ULONG_MAX);return static_cast<ULONG>(n);}
PUCHAR mut(const Bytes& b){return const_cast<PUCHAR>(b.data());}
struct Alg{BCRYPT_ALG_HANDLE h{};Alg(LPCWSTR id,ULONG flags=0){nt(BCryptOpenAlgorithmProvider(&h,id,nullptr,flags));}~Alg(){if(h)BCryptCloseAlgorithmProvider(h,0);}Alg(const Alg&)=delete;};
struct BKey{BCRYPT_KEY_HANDLE h{};~BKey(){if(h)BCryptDestroyKey(h);}};
struct Hash{BCRYPT_HASH_HANDLE h{};~Hash(){if(h)BCryptDestroyHash(h);}};
struct Provider{NCRYPT_PROV_HANDLE h{};Provider(){nc(NCryptOpenStorageProvider(&h,MS_KEY_STORAGE_PROVIDER,0));}~Provider(){if(h)NCryptFreeObject(h);}};
struct CKey:Key{NCRYPT_KEY_HANDLE h{};Purpose p;explicit CKey(Purpose q):p(q){}~CKey(){if(h)NCryptFreeObject(h);}};
struct Secret{NCRYPT_SECRET_HANDLE h{};~Secret(){if(h)NCryptFreeObject(h);}};
struct Wipe{Bytes& b;~Wipe(){if(!b.empty())SecureZeroMemory(b.data(),b.size());}};
CKey& key(const KeyPtr&k){auto p=dynamic_cast<CKey*>(k.get());ck(p);return *p;}
DWORD magic(Purpose p,bool priv){return p==Purpose::signing?(priv?BCRYPT_ECDSA_PRIVATE_P256_MAGIC:BCRYPT_ECDSA_PUBLIC_P256_MAGIC):(priv?BCRYPT_ECDH_PRIVATE_P256_MAGIC:BCRYPT_ECDH_PUBLIC_P256_MAGIC);}
LPCWSTR alg(Purpose p){return p==Purpose::signing?NCRYPT_ECDSA_P256_ALGORITHM:NCRYPT_ECDH_P256_ALGORITHM;}
std::wstring keyName(const string&s){ck(s.size()>=20&&s.size()<=100&&s.rfind("ObservatoryRelay-",0)==0);std::wstring o;for(unsigned char c:s){ck((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='-');o+=(wchar_t)c;}return o;}
Bytes blob(Purpose p,const Bytes&spki,const Bytes*scalar=nullptr){auto xy=spkiPoint(spki);BCRYPT_ECCKEY_BLOB header{magic(p,scalar!=nullptr),32};Bytes b(sizeof(header));std::memcpy(b.data(),&header,sizeof(header));b.insert(b.end(),xy.begin(),xy.end());if(scalar){ck(scalar->size()==32);b.insert(b.end(),scalar->begin(),scalar->end());}return b;}
Bytes nPublic(const CKey& k){DWORD n=0;nc(NCryptExportKey(k.h,0,BCRYPT_ECCPUBLIC_BLOB,nullptr,nullptr,0,&n,0));ck(n==sizeof(BCRYPT_ECCKEY_BLOB)+64);Bytes b(n);nc(NCryptExportKey(k.h,0,BCRYPT_ECCPUBLIC_BLOB,nullptr,b.data(),len(b.size()),&n,0));BCRYPT_ECCKEY_BLOB h;std::memcpy(&h,b.data(),sizeof(h));ck(h.cbKey==32&&h.dwMagic==magic(k.p,false)&&n==b.size());return pointToSpki(Bytes(b.begin()+sizeof(h),b.end()));}
DWORD objlen(BCRYPT_ALG_HANDLE h){DWORD v=0,n=0;nt(BCryptGetProperty(h,BCRYPT_OBJECT_LENGTH,(PUCHAR)&v,sizeof(v),&n,0));ck(n==sizeof(v)&&v<=4*1024*1024);return v;}
}
struct WHash final:Hasher{Alg a{BCRYPT_SHA256_ALGORITHM};Bytes obj;Hash h;bool done=false;WHash():obj(objlen(a.h)){nt(BCryptCreateHash(a.h,&h.h,obj.data(),len(obj.size()),nullptr,0,0));}~WHash(){if(h.h){BCryptDestroyHash(h.h);h.h=nullptr;}if(!obj.empty())SecureZeroMemory(obj.data(),obj.size());}void update(const Bytes& b)override{ck(!done);nt(BCryptHashData(h.h,mut(b),len(b.size()),0));}Bytes finish()override{ck(!done);done=true;Bytes o(32);nt(BCryptFinishHash(h.h,o.data(),32,0));return o;}};
struct WinCrypto final:Crypto{
 std::unique_ptr<Hasher> shaStream()override{return std::make_unique<WHash>();}
 std::shared_ptr<Provider> provider=std::make_shared<Provider>();
 Bytes random(size_t n)override{ck(n<=1024*1024);Bytes b(n);nt(BCryptGenRandom(nullptr,b.data(),len(n),BCRYPT_USE_SYSTEM_PREFERRED_RNG));return b;}
 Bytes digest(const Bytes&b,const Bytes* secret){Alg a(BCRYPT_SHA256_ALGORITHM,secret?BCRYPT_ALG_HANDLE_HMAC_FLAG:0);Bytes obj(objlen(a.h));Wipe wo{obj};Hash hash;nt(BCryptCreateHash(a.h,&hash.h,obj.data(),len(obj.size()),secret?mut(*secret):nullptr,secret?len(secret->size()):0,0));nt(BCryptHashData(hash.h,mut(b),len(b.size()),0));Bytes o(32);nt(BCryptFinishHash(hash.h,o.data(),32,0));return o;}
 Bytes sha256(const Bytes&b)override{return digest(b,nullptr);}
 Bytes hmac256(const Bytes&k,const Bytes&b)override{return digest(b,&k);}
 Bytes hkdf256(const Bytes&ikm,const Bytes&salt,const Bytes&info)override{Alg a(BCRYPT_KDF_HKDF);BKey k;nt(BCryptGenerateSymmetricKey(a.h,&k.h,nullptr,0,mut(ikm),len(ikm.size()),0));wchar_t hash[]=BCRYPT_SHA256_ALGORITHM;nt(BCryptSetProperty(k.h,BCRYPT_HKDF_HASH_ALGORITHM,(PUCHAR)hash,sizeof(hash),0));nt(BCryptSetProperty(k.h,BCRYPT_HKDF_SALT_AND_FINALIZE,mut(salt),len(salt.size()),0));BCryptBuffer b{len(info.size()),KDF_HKDF_INFO,mut(info)};BCryptBufferDesc desc{BCRYPTBUFFER_VERSION,1,&b};Bytes out(32);ULONG n=0;nt(BCryptKeyDerivation(k.h,&desc,out.data(),32,&n,0));ck(n==32);return out;}
 KeyPtr generate(Purpose p,const string&name)override{auto k=std::make_shared<CKey>(p);auto n=name.empty()?std::wstring():keyName(name);nc(NCryptCreatePersistedKey(provider->h,&k->h,alg(p),name.empty()?nullptr:n.c_str(),0,0));DWORD usage=p==Purpose::signing?NCRYPT_ALLOW_SIGNING_FLAG:NCRYPT_ALLOW_KEY_AGREEMENT_FLAG;DWORD noExport=0;nc(NCryptSetProperty(k->h,NCRYPT_KEY_USAGE_PROPERTY,(PBYTE)&usage,sizeof(usage),0));nc(NCryptSetProperty(k->h,NCRYPT_EXPORT_POLICY_PROPERTY,(PBYTE)&noExport,sizeof(noExport),0));nc(NCryptFinalizeKey(k->h,NCRYPT_SILENT_FLAG));nPublic(*k);return k;}
 KeyPtr open(Purpose p,const string& name)override{auto k=std::make_shared<CKey>(p);auto n=keyName(name);nc(NCryptOpenKey(provider->h,&k->h,n.c_str(),0,NCRYPT_SILENT_FLAG));nPublic(*k);return k;}
 #ifdef OBSRELAY_TEST_FIXTURE
 KeyPtr importFixture(Purpose p,const Bytes&pkcs8,const Bytes&spki)override{
   // Only canonical Node/OpenSSL synthetic fixture encoding, exact private layout. No product private-key import.
   auto pre=unhex("308187020100301306072a8648ce3d020106082a8648ce3d030107046d306b0201010420",36);
   const Bytes tail=unhex("a14403420004",6),xy=spkiPoint(spki);
   ck(pkcs8.size()==pre.size()+32+tail.size()+64&&std::equal(pre.begin(),pre.end(),pkcs8.begin())&&std::equal(tail.begin(),tail.end(),pkcs8.begin()+pre.size()+32)&&std::equal(xy.begin(),xy.end(),pkcs8.end()-64));
   Bytes scalar(pkcs8.begin()+pre.size(),pkcs8.begin()+pre.size()+32);Wipe ws{scalar};auto b=blob(p,spki,&scalar);Wipe wb{b};auto k=std::make_shared<CKey>(p);nc(NCryptImportKey(provider->h,0,BCRYPT_ECCPRIVATE_BLOB,nullptr,&k->h,b.data(),len(b.size()),NCRYPT_SILENT_FLAG));ck(nPublic(*k)==spki);return k;
 }
 #endif
 Bytes spki(const KeyPtr& k)override{return nPublic(key(k));}
 Bytes sign(const KeyPtr& k,const Bytes&m)override{auto&x=key(k);ck(x.p==Purpose::signing);auto h=sha256(m);DWORD n=0;nc(NCryptSignHash(x.h,nullptr,h.data(),32,nullptr,0,&n,NCRYPT_SILENT_FLAG));ck(n==64);Bytes r(64);nc(NCryptSignHash(x.h,nullptr,h.data(),32,r.data(),64,&n,NCRYPT_SILENT_FLAG));ck(n==64);return rawToDer(r);}
 bool verify(const Bytes&s,const Bytes&m,const Bytes&d)override{try{auto b=blob(Purpose::signing,s),raw=derToRaw(d),hash=sha256(m);Alg a(BCRYPT_ECDSA_P256_ALGORITHM);BKey k;nt(BCryptImportKeyPair(a.h,nullptr,BCRYPT_ECCPUBLIC_BLOB,&k.h,b.data(),len(b.size()),0));return BCryptVerifySignature(k.h,nullptr,hash.data(),32,raw.data(),64,0)>=0;}catch(...){return false;}}
 Bytes ecdh(const KeyPtr&k,const Bytes&s)override{auto&x=key(k);ck(x.p==Purpose::encryption);auto b=blob(Purpose::encryption,s);CKey remote(Purpose::encryption);nc(NCryptImportKey(provider->h,0,BCRYPT_ECCPUBLIC_BLOB,nullptr,&remote.h,b.data(),len(b.size()),NCRYPT_SILENT_FLAG));Secret secret;nc(NCryptSecretAgreement(x.h,remote.h,&secret.h,0));Bytes out(32);DWORD n=0;nc(NCryptDeriveKey(secret.h,BCRYPT_KDF_RAW_SECRET,nullptr,out.data(),32,&n,0));ck(n==32);std::reverse(out.begin(),out.end());return out;}
 Bytes aes(bool encrypting,const Bytes&key,const Bytes&iv,const Bytes&aad,const Bytes&data){ck(key.size()==32&&iv.size()==12&&(encrypting||data.size()>=16));size_t n=encrypting?data.size():data.size()-16;ck(n<=3*1024*1024);Alg a(BCRYPT_AES_ALGORITHM);wchar_t mode[]=BCRYPT_CHAIN_MODE_GCM;nt(BCryptSetProperty(a.h,BCRYPT_CHAINING_MODE,(PUCHAR)mode,sizeof(mode),0));Bytes obj(objlen(a.h));Wipe wo{obj};BKey k;nt(BCryptGenerateSymmetricKey(a.h,&k.h,obj.data(),len(obj.size()),mut(key),32,0));Bytes tag(16);if(!encrypting)std::copy(data.end()-16,data.end(),tag.begin());BCRYPT_AUTHENTICATED_CIPHER_MODE_INFO auth;BCRYPT_INIT_AUTH_MODE_INFO(auth);auth.pbNonce=mut(iv);auth.cbNonce=12;auth.pbAuthData=mut(aad);auth.cbAuthData=len(aad.size());auth.pbTag=tag.data();auth.cbTag=16;Bytes out(std::max<size_t>(1,n));ULONG z=0;unsigned char empty=0;PUCHAR in=n?mut(data):&empty;auto r=encrypting?BCryptEncrypt(k.h,in,len(n),&auth,nullptr,0,out.data(),len(out.size()),&z,0):BCryptDecrypt(k.h,in,len(n),&auth,nullptr,0,out.data(),len(out.size()),&z,0);if(r<0||z!=n){wipe(out);throw std::runtime_error("authentication_failed");}out.resize(n);if(encrypting)out.insert(out.end(),tag.begin(),tag.end());return out;}
 Bytes encrypt(const Bytes&k,const Bytes&i,const Bytes&a,const Bytes&p)override{return aes(true,k,i,a,p);}
 Bytes decrypt(const Bytes&k,const Bytes&i,const Bytes&a,const Bytes&p)override{return aes(false,k,i,a,p);}
 Bytes dpapi(bool protect,const Bytes&d,const Bytes&e){ck(d.size()<=8*1024*1024&&e.size()<=1024);DATA_BLOB in{len(d.size()),mut(d)},entropy{len(e.size()),mut(e)},out{};BOOL ok=protect?CryptProtectData(&in,L"Observatory relay",&entropy,nullptr,nullptr,CRYPTPROTECT_UI_FORBIDDEN,&out):CryptUnprotectData(&in,nullptr,&entropy,nullptr,nullptr,CRYPTPROTECT_UI_FORBIDDEN,&out);ck(ok);Bytes b(out.pbData,out.pbData+out.cbData);if(out.pbData){SecureZeroMemory(out.pbData,out.cbData);LocalFree(out.pbData);}return b;}
 Bytes protect(const Bytes&d,const Bytes&e)override{return dpapi(true,d,e);}
 Bytes unprotect(const Bytes&d,const Bytes&e)override{return dpapi(false,d,e);}
 void wipe(Bytes& b)noexcept override{if(!b.empty())SecureZeroMemory(b.data(),b.size());b.clear();}
};
std::unique_ptr<Crypto> platformCrypto(){return std::make_unique<WinCrypto>();}
}
