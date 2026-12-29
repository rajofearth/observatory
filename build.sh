#!/usr/bin/env bash
# This is the explicitly isolated QA branch, not a production signing target.
echo 'Refusing production build on physical QA branch. Use tools/build-physical-qa.sh with disposable QA signer, or switch to the appropriate production branch.' >&2
exit 2
