# AgroShift backend

This Java 21 Spring Boot service runs Ask AgroShift and Field Lens. The Render Blueprint uses Gemini. A photo requires consent for each upload. Use only non-sensitive crop photos with the free tier.

## Deployment

1. In Neon, select Connect and copy the pooled Java JDBC string with credentials and TLS enabled.
2. In Render, choose New > Blueprint, connect abdulrehman688/agroshift_ai and select the agroshift-render branch. Use render.yaml and the free plan.
3. Set NEON_JDBC_URL to the JDBC string and GEMINI_API_KEY to a fresh Gemini key. Keep both in Render. The database role must be able to create the agroshift_usage table.
4. Verify GET /v1/health, then test a chat request and a consented photo. A successful health check alone does not verify Gemini access.
5. In the Android development checkout, build with ./gradlew :app:assemblePreview -PagroshiftBackendUrl=https://YOUR-SERVICE.onrender.com using the verified service origin. Without an origin the assistant is disabled.

## Routes

- GET /v1/health wakes the service without spending Gemini quota.
- POST /v1/chat accepts JSON with lang, messages and optional analysis. Send an installation UUID in X-Install-Id.
- POST /v1/lens accepts a multipart photo and JSON request with X-Install-Id and Idempotency-Key UUID headers. The service re-encodes the image and checks the response against supplied evidence.

Hourly chat limits default to 60 per install and 600 overall. Photo limits default to 12 and 300. Neon stores aggregate counters only. Per-install counters and cached photo responses reset on restart. Gemini quotas apply separately.

## Development

From the repo root run ./gradlew -p backend -Pneon test bootJar for the deployment build. Tests use simulated Gemini responses. With NEON_JDBC_URL unset, local runs use in-memory limits only. Without GEMINI_API_KEY the default assistant returns HTTP 503.
