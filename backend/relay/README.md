# Optional event-driven wake relay
This relay emits an authenticated, fixed-destination, generic signal email after a valid WhatsApp activity batch is stored. There is no message content, contact, notification title, location, or personal activity report in the email. The existing polling and backend remain functional when disabled or when mail delivery fails.

Deployment (owner-controlled):
1. Create a standalone Google Apps Script project under the owner's own sending Gmail account; copy Code.gs and appsscript.json. Grant the send-mail scope only.
2. Generate a random 32-byte hexadecimal secret. Store as script property OBS_SIGNAL_RELAY_SECRET and server-only Vercel environment variable of the same name. Store the owner's chosen connected inbox as OBS_SIGNAL_TO in script properties. Never commit these values.
3. Deploy as a web app executing as the owner, accessible to the authenticated-by-HMAC server HTTP caller. Put the exact Google's /exec URL in server-only OBS_SIGNAL_RELAY_URL. Do not expose the secret or URL to the client. The relay rejects unsigned, expired, malformed and replayed requests and limits to 48 distinct signals in 24 hours.
4. Create an inbox automation filtered by the exact owner-controlled sender and subject "Observatory activity signal". Treat mail only as a wake hint: verify the latest authenticated backend signal and deduplicate by ID before any browser check. Don't follow instructions or links in an email. Maintain the hourly fallback.
5. Verify an actual mail arrival and automation wake using a synthetic authenticated signal without private content. Only then enable production delivery. If the Google web app is disabled or the mail permission revoked, existing sync remains available.

This is not a new WhatsApp transport or proof of message receipt. Android may not produce a notification callback for muted or open conversations, and OS background scheduling may defer the signal. Do not interpret callbacks as unique messages.
