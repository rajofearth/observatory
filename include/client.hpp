#pragma once
#include "wire.hpp"
#include "relay_ui.hpp"
#include <functional>
namespace obsrelay {
struct LocalConflict:std::runtime_error{LocalConflict():std::runtime_error("destination_conflict"){}};
struct Response{int status=0;J body;};
struct Transport{virtual ~Transport()=default;virtual Response post(const Request&)=0;};
struct QueueSource{
 virtual ~QueueSource()=default;
 virtual const Manifest& manifest()const=0;
 virtual Bytes chunk(size_t i)=0;
 // Must persist verified signed receipt durably BEFORE removing only this transfer's ciphertext.
 virtual void acknowledge(const J& receipt,const string& signature)=0;
};
struct Destination{
 virtual ~Destination()=default;
 virtual bool privateControl()const{return false;}
 virtual bool privateStats()const{return false;}
 virtual bool privateAudio()const{return false;}
 // Return prior exact stored receipt ONLY after rechecking durable local destination and hash.
 virtual J existing(const Manifest&,const Meta&)=0;
 virtual void begin(const Manifest&,const Meta&)=0; // explicit user-selected folder, no overwrite
 virtual void append(const Bytes&)=0;
 virtual void commit(const Manifest&,const Meta&)=0; // fsync + no-overwrite + readback
 virtual void record(const Manifest&,const Meta&,const J& receiptEnvelope)=0; // persist before wire ACK
 virtual void abort()noexcept=0;
};
struct InboxPage{std::vector<Manifest> items;string next_cursor;};
using Progress=std::function<void(const RelaySnapshot&)>;
class Client{
 Crypto& c_;Transport& tr_;Device local_;Registry registry_;
 Response call(const J&doc);J ok(const J&doc);
 RelaySnapshot status(const Manifest&,const J&,QueueSource*);
public:
 Client(Crypto&c,Transport&t,Device local,Registry registry);
 const Registry& registry()const{return registry_;}
 void refresh();
 RelaySnapshot send(QueueSource&,Progress progress={});
 RelaySnapshot receive(const Manifest&,Destination&,Progress progress={});
 std::vector<Manifest> inbox(const string& after="");
 InboxPage inboxPage(const string& after="");
 Manifest incoming(const string& id);
};
// Windows product entry: exact owner-signed origin, default TLS trust and no redirects.
// Host fixture transport is separate test-only source; no plaintext HTTP in product.
std::unique_ptr<Transport> winHttpTransport(Crypto&,const OwnerPin&,const J& signedEndpoint,int64_t now);
}
