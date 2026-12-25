# EduIDE for programming exercises

With [EduIDE](https://github.com/EduIDE), students edit an exercise in the browser: the button "Open in the browser" starts
an IDE with their repository. MEITREX only links to it. EduIDE is an installation of its own, with its own charts,
because it brings cluster-wide parts (CRDs, Envoy Gateway) and three host names. Everything else about programming
exercises works without it.

**Not tried with a real EduIDE yet.** The launch was built from the code and documentation of EduIDE 3.2 and tested against
mocks only. Go through "Try it" before you offer it to students.

## What the cluster needs

- Envoy Gateway, cert-manager and a network plugin that enforces NetworkPolicies
- three host names for EduIDE, see its [documentation](https://github.com/EduIDE/Docs)
- **a certificate for MEITREX that is publicly trusted**: IDE sessions clone over HTTPS, and we know of no way to give
  them the certificate of a private authority
- the address of MEITREX must be reachable from IDE sessions, which can't reach private address ranges by default (see the
  end of [`values.example.yaml`](../../deploy/eduide/values.example.yaml))

## Install EduIDE

1. Create two clients in the realm of MEITREX, as described in EduIDE's guide "Setting Up Keycloak":
   `eduide`, public, redirect URI `https://eduide.example.org/*`; and `eduide-gateway`, confidential, redirect URI
   `https://instance.eduide.example.org/oauth2/callback`.
2. Store the secret of the second client:

   ```bash
   kubectl create namespace eduide
   kubectl -n eduide create secret generic eduide-oidc --from-file=client-secret=<file>
   ```
3. Copy [`values.example.yaml`](../../deploy/eduide/values.example.yaml), put in your host names, and install:

   ```bash
   helm upgrade --install eduide-cluster oci://ghcr.io/eduide/charts/eduide-cluster --version 3.2.0 \
     --namespace eduide-system --create-namespace --set clusterName=<name>
   helm upgrade --install eduide oci://ghcr.io/eduide/charts/eduide --version 3.2.0 \
     --namespace eduide --values values.yaml
   ```

## Switch it on in MEITREX

```yaml
programming:
  eduide:
    enabled: true
    url: https://eduide.example.org
    templates:            # language template of MEITREX -> template of EduIDE
      java-gradle: java-25-standalone
      java-maven: java-25-standalone
      python-pytest: python-standalone
```

Administrators can still switch it off for the platform or a course, and staff for a single exercise.

## Try it

As a student, open an exercise and check: the IDE starts without a second sign-in; the files are there; a commit pushed
from Source Control appears in MEITREX as a submission. If the clone fails, the message in the IDE speaks of Artemis: that
text is EduIDE's, and it means that the student has to start again from MEITREX.

| Message | Cause |
|---|---|
| "must be an https URL without credentials" | `gitUriAllowCredentials` is not set for the template |
| host not allowed | `allowedHosts` lacks the host name of MEITREX |
| time-out while cloning | MEITREX resolves to a private address, see `sessionEgress` |
| certificate error while cloning | the certificate is not publicly trusted |

The token in the clone URL opens one repository of one student for 30 days. It stays in `.git/config` of the saved workspace.
EduIDE is not available with Docker Compose, because it needs Kubernetes.

The realm lets each refresh token be used once. If the gateway of EduIDE asks for a sign-in again and again, look there first; we
have not tried it.

## When a user is deleted

MEITREX deletes the tokens, so a workspace can no longer read or push. The workspace itself belongs to EduIDE, which removes
it 14 days after its last use plus 24 hours, unless you have changed that. To delete it sooner you need the user name, so note
it **before** you delete the account:

```bash
owner=$(printf %s '<user name>' | sha256sum | cut -c1-40)
kubectl -n eduide delete idesessions,ideworkspaces -l "eduide.github.io/owner-hash=$owner"
```

We took this from the code of EduIDE 3.2 and have not tried it. Look at what it selects first, with `get` instead of `delete`.
