# Native media control candidate

The native worker uses the original signed and encrypted relay wire. This is not a new endpoint or a production enablement. Exclusive reserved media MIME is routed through ControlTransport; the generic file destination refuses it before opening any file. Incoming control is bounded and exact canonical JSON, independently signed by the paired peer and bound to sender/recipient/inner filename/expiry. The engine validates grant, correlated requests, replies, scope, time and duplicate state. The Windows current-user DPAPI state is persisted before its protected receipt; only then may a signed ACK be transmitted. Lost ACK retry returns the prior verified receipt without reapplying. Outgoing pending request is persisted before staging and checked against the current scope on each HTTP action. Media-control queue and receipts have separate bounded storage. No arbitrary local file destination, no generic raw-media data export.

Worker stdin RPC follows the existing one-request JSON protocol. Media commands:
- media_state {offset?}: local summary, no network
- media_list {after?}: dedicated control inbox only
- media_accept {id}: explicit receive/verify/apply/ACK; tiny result only with receipt verified
- media_request {operation,args}: sign and persist correlated list/thumbnail/range request
- media_retry {}: exact pending request, no new ID
- media_clear {}: revoke local scope/cache only, no network or source deletion
- media_thumbnail {item_id,revision}: verified bounded JPEG only
Range verification is implemented, but selected file assembly or copying to arbitrary desktop path is NOT implemented. Ordinary list/receive and queue cannot handle control MIME. Final engine bounded cache (8eacb65) clears superseded payloads while preserving grant and accepted-control hashes. 

Verification: test/media-control-gate.sh exercises actual signed Java f300ba9 source and native C++ over isolated localhost HTTP. Tests use disposable synthetic keys and in-memory/test filesystem store, not real media, production relay or actual Windows DPAPI. Build-worker.sh compiles ARM64 using native CNG, WinHTTP and DPAPI, with no NodeJS/WebView. PE inspection is a static check: Windows hardware runtime, actual enrolled devices, DPAPI and user media workflows remain unverified. Existing Android and production APIs remain unchanged.
