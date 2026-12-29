#pragma once
#include <cstdint>
#include <memory>
#include <string>
#include <vector>
namespace obsrelay {
using Bytes=std::vector<unsigned char>;
using std::string;
enum class Purpose{signing,encryption};
struct Key{virtual ~Key()=default;};
using KeyPtr=std::shared_ptr<Key>;
struct Hasher{virtual ~Hasher()=default; virtual void update(const Bytes&)=0; virtual Bytes finish()=0;};
struct Crypto{
 virtual ~Crypto()=default;
 virtual Bytes random(size_t n)=0;
 virtual Bytes sha256(const Bytes& b)=0;
 virtual std::unique_ptr<Hasher> shaStream()=0;
 virtual Bytes hmac256(const Bytes& key,const Bytes& b)=0;
 virtual Bytes hkdf256(const Bytes& ikm,const Bytes& salt,const Bytes& info)=0;
 // Empty local name means ephemeral key. Nonempty name creates a nonexportable current-user persistent key.
 virtual KeyPtr generate(Purpose p,const string& localName={})=0;
 virtual KeyPtr open(Purpose p,const string& localName)=0;
 #ifdef OBSRELAY_TEST_FIXTURE
 virtual KeyPtr importFixture(Purpose p,const Bytes& pkcs8,const Bytes& publicSpki)=0; // synthetic only; not compiled into native product
 #endif
 virtual Bytes spki(const KeyPtr& k)=0;
 virtual Bytes sign(const KeyPtr& k,const Bytes& message)=0; // strict DER ECDSA P-256, SHA-256
 virtual bool verify(const Bytes& spki,const Bytes& msg,const Bytes& signature)=0;
 virtual Bytes ecdh(const KeyPtr& local,const Bytes& remoteSpki)=0; // 32B big-endian raw secret
 virtual Bytes encrypt(const Bytes& key,const Bytes& iv,const Bytes& aad,const Bytes& plain)=0; // ciphertext || tag
 virtual Bytes decrypt(const Bytes& key,const Bytes& iv,const Bytes& aad,const Bytes& encrypted)=0;
 virtual Bytes protect(const Bytes& data,const Bytes& entropy)=0; // current-user DPAPI, Windows only
 virtual Bytes unprotect(const Bytes& data,const Bytes& entropy)=0;
 virtual void wipe(Bytes& b) noexcept=0;
};
std::unique_ptr<Crypto> platformCrypto();
Bytes bytes(const string& s);string ascii(const Bytes& b);string hex(const Bytes& b);Bytes unhex(const string& h,size_t exact);
string base64(const Bytes& b);Bytes unbase64(const string& s,size_t max,size_t min=1);
Bytes derToRaw(const Bytes& der);Bytes rawToDer(const Bytes& raw);
Bytes spkiPoint(const Bytes& spki);Bytes pointToSpki(const Bytes& point);
}
