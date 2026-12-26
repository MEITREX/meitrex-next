# 0023: Settings on three levels

**Date:** December 2026  
**Status:** Accepted

## Context

Much of the behaviour of the first platform was fixed in the code or in configuration files of a service: how fast scores fall, how many points a quest gives, whether a feature exists. To change it, somebody had to start the service
again, and a course could not differ from the others.

Universities and lecturers want different things. Some decisions, however, are up to the operator alone.

## Decision

A module declares its settings with a name, a description, a default and a permitted range. A value can be given on three levels:

1. **Deployment:** fixed in the configuration of the installation. Nobody can change it in the application.
2. **Installation:** changed by administrators of the platform, on the administration page.
3. **Course:** changed by the administrators of a course, for those settings where it makes sense.

The first of these that has a value counts, where the course comes before the installation. For some switches, "off" for the installation can't be overruled by a course. Where a course costs money, such as with the tokens of the AI, only administrators of the platform can give it a value of its own.

Things that only an operator can know, such as addresses and passwords, are not settings but configuration. The same holds for limits that protect the process, such as memory and requests at the same time: they depend on the machine.

## Consequences

- Changes take effect without a restart, on every instance within a short time.
- The administration page and the [reference](../reference/settings.md) are made from the declarations, so they are complete.
- A mistake in a fixed setting stops the core when it starts, not later.
- Every combination has to work. What is switched off has to disappear from the pages as well.
- Many settings make the page long. It is divided by areas.
