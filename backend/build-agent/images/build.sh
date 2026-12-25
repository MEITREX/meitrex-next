#!/bin/sh
# Builds the images that the exercise templates use. Further arguments go to docker build.
set -e
cd "$(dirname "$0")"
templates=../../modules/programming/src/main/resources/programming/templates
docker build "$@" -t ghcr.io/meitrex/build-java:25 -f java/Dockerfile "$templates"
docker build "$@" -t ghcr.io/meitrex/build-python:3.14 python
