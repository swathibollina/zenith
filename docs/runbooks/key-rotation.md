# Runbook: rotate the JWT signing key

**Service:** identity-service
**Goal:** switch to a new signing key with **no one logged out** and **no token breaking**.
**When:** on a schedule (for example every 90 days), or NOW if the key may have leaked.

## How it stays safe

Old tokens are signed with the old key. They keep working as long as the old
key's **public half** stays published at `/oauth2/jwks`. So we never swap keys
in one hard cut. We overlap:

```text
before:   sign with OLD        publish OLD
overlap:  sign with NEW        publish NEW + OLD      <- both verify
after:    sign with NEW        publish NEW
```

The wait window only needs to cover the **access token life** (10 minutes
today): after that, no live token signed with the old key exists.

## Steps

1. Make the new key, next to the old one, in the same file. Name it by date:

   ```bash
   cd services/identity-service
   keytool -genkeypair -alias zenith-jwt-2027-01 -keyalg RSA -keysize 2048 \
     -storetype PKCS12 -keystore local/identity-keystore.p12 \
     -storepass dev-keystore-password -dname "CN=zenith-identity" -validity 3650
   ```

2. Put the NEW name first, keep the old one behind it:

   ```bash
   export JWT_KEY_ALIASES="zenith-jwt-2027-01,zenith-jwt"
   ```

3. Restart the service. Check the log line:

   ```text
   JWT signing key: kid=<new kid> (alias 'zenith-jwt-2027-01'); retired keys still published: 1
   ```

4. Check `/oauth2/jwks`: it must list **two** kids. New tokens now carry the
   new kid (decode one and look).

5. Wait out the window (access token life + margin).

6. Drop the old name and restart once more:

   ```bash
   export JWT_KEY_ALIASES="zenith-jwt-2027-01"
   ```

   `/oauth2/jwks` is back to one kid. Optionally delete the old key from the
   file: `keytool -delete -alias zenith-jwt -keystore local/identity-keystore.p12`.

## If something goes wrong

Put the old alias back FIRST in `JWT_KEY_ALIASES` and restart - the old key
signs again, exactly like before the rotation.

## Notes

- **Leaked key?** Skip the niceties: remove the old alias immediately
  (step 6 right away). Tokens it signed must die; that is the point.
- Refresh tokens are not JWTs - rotation does not touch them. (Today they
  live in memory and die on any restart anyway; Step 9 moves them to the
  database.)
- Never commit the keystore. `.gitignore` blocks `*.p12`, keep it that way.