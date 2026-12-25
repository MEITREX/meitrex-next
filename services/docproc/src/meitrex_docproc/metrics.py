"""Prometheus metrics. Labels are endpoint and outcome only, never anything from a request."""

from prometheus_client import Counter, Gauge, Histogram

REQUESTS = Counter("docproc_requests", "Finished requests", ["endpoint", "outcome"])
RUNNING = Gauge("docproc_running", "Requests being worked on")
SECONDS = Histogram(
    "docproc_request_seconds",
    "Duration of finished requests",
    ["endpoint"],
    buckets=(0.5, 1, 2, 5, 10, 30, 60, 120, 300, 600, 1800, 3600, 7200),
)
SOURCE_BYTES = Counter("docproc_source_bytes", "Bytes read from object storage", ["endpoint"])
