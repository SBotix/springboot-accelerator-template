#!/usr/bin/env bash
# Generates a local JWT signed with HMAC-SHA256 for development and Postman testing.
#
# Usage:
#   ./scripts/generate-local-jwt.sh                    # default: developer@local.dev, 24h expiry
#   ./scripts/generate-local-jwt.sh admin@company.com  # custom email
#   ./scripts/generate-local-jwt.sh admin@company.com 48  # custom email, 48h expiry
#
# The generated token can be used as:
#   curl -H "Authorization: Bearer <token>" http://localhost:8080/api/v1/reference/types
#
# IMPORTANT: The secret MUST match the value in application-local.yaml → security.jwt.local-secret

set -euo pipefail

SECRET="this-is-a-local-dev-secret-minimum-32-characters-long!!"
EMAIL="${1:-developer@local.dev}"
HOURS="${2:-24}"

python3 -c "
import json, hmac, hashlib, base64, time, sys

secret = sys.argv[1]
email  = sys.argv[2]
hours  = int(sys.argv[3])

now = int(time.time())
exp = now + (hours * 3600)

def b64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b'=').decode()

header = b64url(json.dumps({'alg': 'HS256', 'typ': 'JWT'}, separators=(',', ':')).encode())
payload = b64url(json.dumps({
    'email': email,
    'sub': email,
    'iss': 'local-dev',
    'aud': 'reference-service',
    'iat': now,
    'exp': exp
}, separators=(',', ':')).encode())

sig = b64url(hmac.new(
    secret.encode(), f'{header}.{payload}'.encode(), hashlib.sha256
).digest())

print(f'{header}.{payload}.{sig}')
" "$SECRET" "$EMAIL" "$HOURS"
