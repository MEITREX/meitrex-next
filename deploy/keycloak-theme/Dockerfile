# The sign-in pages as a small image that the chart copies into the unchanged Keycloak image.
# Build context: frontend/keycloak-theme
FROM busybox:1.38.0@sha256:850f8d5ddea5167d5818f023fbbf809d9dcffc9d3c844e597e26b27b401ab7d5
COPY . /themes/
USER 10001:10001
CMD ["ls", "/themes"]
