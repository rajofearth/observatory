// HOST QA BACKEND ONLY. Never linked into Windows product.
#ifndef OBSRELAY_TEST_FIXTURE
#error Synthetic host backend is test-only
#endif
#include "crypto.hpp"
#include <openssl/evp.h>
#include <openssl/ec.h>
#include <openssl/x509.h>
#include <openssl/hmac.h>
#include <openssl/kdf.h>
#include <openssl/rand.h>
#include <openssl/crypto.h>
#include <stdexcept>
#include <algorithm>
namespace obsrelay {
namespace {
void ck(bool b){if(!b)throw std::runtime_error("crypto_failure");}
template<class T,void(*F)(T*)>using P=std::unique_ptr<T,decltype(F)>;
struct OKey:Key{EVP_PKEY* p;Purpose purpose;OKey(EVP_PKEY*k,Purpose q):p(k),purpose(q){}~OKey(){EVP_PKEY_free(p);}};
OKey& key(const KeyPtr& k){auto p=dynamic_cast<OKey*>(k.get());ck(p!=nullptr);return *p;}
P<EVP_PKEY,EVP_PKEY_free> pub(const Bytes& b){spkiPoint(b);const unsigned char*p=b.data();auto r=P<EVP_PKEY,EVP_PKEY_free>(d2i_PUBKEY(nullptr,&p,b.size()),EVP_PKEY_free);ck(r&&p==b.data()+b.size()&&EVP_PKEY_base_id(r.get())==EVP_PKEY_EC&&EVP_PKEY_bits(r.get())==256);return r;}
Bytes publicBytes(EVP_PKEY*p){int n=i2d_PUBKEY(p,nullptr);ck(n==91);Bytes b(n);auto q=b.data();ck(i2d_PUBKEY(p,&q)==n);spkiPoint(b);return b;}
}
struct OHash final:Hasher{P<EVP_MD_CTX,EVP_MD_CTX_free> c{EVP_MD_CTX_new(),EVP_MD_CTX_free};bool finished=false;OHash(){ck(c&&EVP_DigestInit_ex(c.get(),EVP_sha256(),nullptr)==1);}void update(const Bytes& b)override{ck(!finished&&EVP_DigestUpdate(c.get(),b.data(),b.size())==1);}Bytes finish()override{ck(!finished);finished=true;Bytes out(32);unsigned n;ck(EVP_DigestFinal_ex(c.get(),out.data(),&n)==1&&n==32);return out;}};
struct OpenSSL final:Crypto{
 std::unique_ptr<Hasher> shaStream()override{return std::make_unique<OHash>();}
 Bytes random(size_t n)override{ck(n<=1024*1024);Bytes b(n);ck(RAND_bytes(b.data(),(int)n)==1);return b;}
 Bytes sha256(const Bytes&b)override{Bytes out(32);unsigned n=0;ck(EVP_Digest(b.data(),b.size(),out.data(),&n,EVP_sha256(),nullptr)==1&&n==32);return out;}
 Bytes hmac256(const Bytes&k,const Bytes&b)override{Bytes out(32);unsigned n;ck(HMAC(EVP_sha256(),k.data(),(int)k.size(),b.data(),b.size(),out.data(),&n)&&n==32);return out;}
 Bytes hkdf256(const Bytes&ikm,const Bytes&salt,const Bytes&info)override{P<EVP_PKEY_CTX,EVP_PKEY_CTX_free>c(EVP_PKEY_CTX_new_id(EVP_PKEY_HKDF,nullptr),EVP_PKEY_CTX_free);Bytes b(32);size_t n=32;ck(c&&EVP_PKEY_derive_init(c.get())>0&&EVP_PKEY_CTX_set_hkdf_md(c.get(),EVP_sha256())>0&&EVP_PKEY_CTX_set1_hkdf_salt(c.get(),salt.data(),(int)salt.size())>0&&EVP_PKEY_CTX_set1_hkdf_key(c.get(),ikm.data(),(int)ikm.size())>0&&EVP_PKEY_CTX_add1_hkdf_info(c.get(),info.data(),(int)info.size())>0&&EVP_PKEY_derive(c.get(),b.data(),&n)>0&&n==32);return b;}
 KeyPtr generate(Purpose p,const string&name)override{ck(name.empty());P<EVP_PKEY_CTX,EVP_PKEY_CTX_free>c(EVP_PKEY_CTX_new_id(EVP_PKEY_EC,nullptr),EVP_PKEY_CTX_free);EVP_PKEY*k=nullptr;ck(c&&EVP_PKEY_keygen_init(c.get())>0&&EVP_PKEY_CTX_set_ec_paramgen_curve_nid(c.get(),NID_X9_62_prime256v1)>0&&EVP_PKEY_keygen(c.get(),&k)>0);return std::make_shared<OKey>(k,p);}
 KeyPtr open(Purpose,const string&)override{throw std::runtime_error("host_fixture_no_keystore");}
 KeyPtr importFixture(Purpose p,const Bytes&der,const Bytes&spki)override{const unsigned char*q=der.data();P<EVP_PKEY,EVP_PKEY_free>k(d2i_AutoPrivateKey(nullptr,&q,der.size()),EVP_PKEY_free);ck(k&&q==der.data()+der.size()&&publicBytes(k.get())==spki);return std::make_shared<OKey>(k.release(),p);}
 Bytes spki(const KeyPtr& k)override{return publicBytes(key(k).p);}
 Bytes sign(const KeyPtr& k,const Bytes&m)override{auto&x=key(k);ck(x.purpose==Purpose::signing);P<EVP_MD_CTX,EVP_MD_CTX_free>c(EVP_MD_CTX_new(),EVP_MD_CTX_free);size_t n=0;ck(c&&EVP_DigestSignInit(c.get(),nullptr,EVP_sha256(),nullptr,x.p)==1&&EVP_DigestSign(c.get(),nullptr,&n,m.data(),m.size())==1&&n<=80);Bytes d(n);ck(EVP_DigestSign(c.get(),d.data(),&n,m.data(),m.size())==1);d.resize(n);derToRaw(d);return d;}
 bool verify(const Bytes& s,const Bytes&m,const Bytes&d)override{try{derToRaw(d);auto k=pub(s);P<EVP_MD_CTX,EVP_MD_CTX_free>c(EVP_MD_CTX_new(),EVP_MD_CTX_free);return c&&EVP_DigestVerifyInit(c.get(),nullptr,EVP_sha256(),nullptr,k.get())==1&&EVP_DigestVerify(c.get(),d.data(),d.size(),m.data(),m.size())==1;}catch(...){return false;}}
 Bytes ecdh(const KeyPtr&k,const Bytes&s)override{auto&x=key(k);ck(x.purpose==Purpose::encryption);auto remote=pub(s);P<EVP_PKEY_CTX,EVP_PKEY_CTX_free>c(EVP_PKEY_CTX_new(x.p,nullptr),EVP_PKEY_CTX_free);size_t n=32;Bytes b(n);ck(c&&EVP_PKEY_derive_init(c.get())>0&&EVP_PKEY_derive_set_peer(c.get(),remote.get())>0&&EVP_PKEY_derive(c.get(),b.data(),&n)>0&&n==32);return b;}
 Bytes aes(bool enc,const Bytes&k,const Bytes&iv,const Bytes&aad,const Bytes&d){ck(k.size()==32&&iv.size()==12&&(enc||d.size()>=16));size_t n=enc?d.size():d.size()-16;ck(n<=3*1024*1024);P<EVP_CIPHER_CTX,EVP_CIPHER_CTX_free>c(EVP_CIPHER_CTX_new(),EVP_CIPHER_CTX_free);ck(c&&EVP_CipherInit_ex(c.get(),EVP_aes_256_gcm(),nullptr,nullptr,nullptr,enc)==1&&EVP_CIPHER_CTX_ctrl(c.get(),EVP_CTRL_GCM_SET_IVLEN,12,nullptr)==1&&EVP_CipherInit_ex(c.get(),nullptr,nullptr,k.data(),iv.data(),enc)==1);int a=0,z=0;ck(EVP_CipherUpdate(c.get(),nullptr,&a,aad.data(),(int)aad.size())==1);Bytes out(n+16);if(!enc)ck(EVP_CIPHER_CTX_ctrl(c.get(),EVP_CTRL_GCM_SET_TAG,16,(void*)(d.data()+n))==1);ck(EVP_CipherUpdate(c.get(),out.data(),&a,d.data(),(int)n)==1);if(EVP_CipherFinal_ex(c.get(),out.data()+a,&z)!=1){wipe(out);throw std::runtime_error("authentication_failed");}ck((size_t)(a+z)==n);if(enc)ck(EVP_CIPHER_CTX_ctrl(c.get(),EVP_CTRL_GCM_GET_TAG,16,out.data()+n)==1);out.resize(n+(enc?16:0));return out;}
 Bytes encrypt(const Bytes&k,const Bytes&i,const Bytes&a,const Bytes&p)override{return aes(true,k,i,a,p);}
 Bytes decrypt(const Bytes&k,const Bytes&i,const Bytes&a,const Bytes&p)override{return aes(false,k,i,a,p);}
 Bytes protect(const Bytes&,const Bytes&)override{throw std::runtime_error("host_fixture_no_dpapi");}
 Bytes unprotect(const Bytes&,const Bytes&)override{throw std::runtime_error("host_fixture_no_dpapi");}
 void wipe(Bytes&b)noexcept override{if(!b.empty())OPENSSL_cleanse(b.data(),b.size());b.clear();}
};
std::unique_ptr<Crypto> platformCrypto(){return std::make_unique<OpenSSL>();}
}
