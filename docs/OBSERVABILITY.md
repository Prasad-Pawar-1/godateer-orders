# Local observability

Spring Boot writes to the console at INFO by default. Each synchronous request returns an `X-Request-ID`. A single UUID-shaped incoming value is accepted, otherwise the server generates one. The application copies that ID into MDC for the request and for its existing verification, invitation and recovery email jobs. A log summary records the HTTP method, Spring route template, status and elapsed milliseconds. Requests without a matched template use `(unmatched)`. Raw URLs, query strings and sensitive headers are excluded.

Set `APP_SLOW_REQUEST_THRESHOLD` to a Spring duration such as `750ms`. The default is `1s`. Set it to `0ms` to keep normal summaries and disable slow-request warnings. A slow request produces one WARN summary. Unexpected failures produce one sanitized stack trace with the exception type and up to 32 frames, with no original error message or cause text.

If you set `LOGGING_FILE_NAME`, Boot's Logback rotation uses a 10 MB file limit, a 100 MB archive cap and seven days of history. Keep that file outside the repository. The app uses the existing Actuator health and Micrometer instrumentation without widening management endpoint access. Existing audit and inventory history remain the authoritative records for individual changes.

Example output with synthetic identifiers:

```text
INFO [requestId:bc6ef81b-acab-408f-928d-324737214264] request method=PUT route=/api/customer/addresses/{id} status=200 duration_ms=17
WARN [requestId:bc6ef81b-acab-408f-928d-324737214264] request_slow method=GET route=/api/products status=200 duration_ms=1042
INFO [requestId:bc6ef81b-acab-408f-928d-324737214264] business_event action=inventory_adjusted product_id=12 movement_id=48
```
