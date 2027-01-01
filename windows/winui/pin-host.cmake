file(SHA256 "${INPUT}" SHA)
file(WRITE "${OUTPUT}" "#pragma once\n#define OBSERVATORY_PERSISTENT_HOST_SHA256 \"${SHA}\"\n")
