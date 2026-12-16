<img src="https://repository-images.githubusercontent.com/232160993/36a03500-3221-11ea-9176-0786b70e4a13"  alt="OpenMRS on FHIR"/>

openmrs-module-smartonfhir
==========================
[![Build Status](https://github.com/openmrs/openmrs-module-smartonfhir/actions/workflows/main.yml/badge.svg)](https://github.com/openmrs/openmrs-module-smartonfhir/actions/workflows/main.yml)
[![codecov](https://codecov.io/gh/openmrs/openmrs-module-smartonfhir/branch/master/graph/badge.svg)](https://codecov.io/gh/openmrs/openmrs-module-smartonfhir)

Makes an OpenMRS server a [SMART App Launch](https://hl7.org/fhir/smart-app-launch/) **resource
server**. Third-party clinical apps authenticate against an external authorization server, are
granted access to one patient's record, and read it through the
[FHIR2 module](https://github.com/openmrs/openmrs-module-fhir2).

## What this module does

Four things, and nothing else:

1. **Publishes the SMART discovery document** at `<fhir base>/.well-known/smart-configuration`, so an
   app can find the authorization server and see what this deployment supports.
2. **Verifies bearer tokens** on FHIR requests and turns a valid one into an OpenMRS session for the
   duration of that single request.
3. **Carries a launch through patient selection**: it accepts the authorization server's launch
   token, establishes a session from it, and hands the clinician's choice of patient back, signed.
4. **Records which apps may be launched** from a patient chart, and starts an EHR launch against one.

**It does not issue tokens and does not hold user credentials.** Anything here that looks like
authentication is either verifying somebody else's token or converting a token this server itself
signed into a session. It also reads and writes no clinical data: every FHIR resource comes from
FHIR2.

Nothing in it is specific to any one app. Any SMART client (a risk dashboard, a growth chart, a
reporting tool) gets the same launch, the same patient selection and the same FHIR access with no
change here. If you are writing one, the discovery document tells it everything it needs; on its own
side it has to send `aud`, use PKCE with `S256`, and read launch context from the token response
rather than from the access token's claims.

### Status

| | |
|---|---|
| Standalone launch with patient selection | Works in a browser with no Keycloak session. Walked end to end in a browser. After an earlier launch in the same browser, it skips the picker and reuses that launch's patient; see [known gaps](#known-gaps-in-this-repo). |
| EHR launch | Works. The launch endpoint issues a handle and redirects to the app; the chart affordance that calls it belongs to the frontend, not here. |
| Bearer-token access to the FHIR API | Works. Tokens verified against the authorization server's published keys. |
| Discovery document | Served, with the fields SMART 2.x requires. |
| EHR launch with encounter context | Works, and advertised as `context-ehr-encounter`. The EHR names the visit, and the token response carries it back as `encounter`. |
| Standalone launch with visit selection | Refused with `501`. Choosing a visit needs a screen, and the RefApp 2.x one went with that UI. |
| Granular (v2) scope enforcement | Not implemented. Scopes are parsed and advertised, never enforced; enforcement belongs in FHIR2's resource providers. |
| Backend Services (`client_credentials`) | Not implemented. |

## Requirements

| | | |
|---|---|---|
| OpenMRS platform | 2.8.8 | Tomcat 9, `javax.servlet` |
| Java runtime | 17 or newer | Bytecode target is 17 (`maven.compiler.release`); also built on 21 |
| fhir2 | 4.2.0 | `provided`; serves every FHIR resource |
| authentication | 2.3.0 | `provided`; owns the bearer scheme's registration |
| webservices.rest | 3.5.0 | `provided`; serves the `smartapp` resource |
| An authorization server | None | Must implement the SMART App Launch extensions: `aud`, PKCE S256, and launch context in the token response. Keycloak 26 with the OpenMRS SMART authenticator plugin is what this is built and tested against. |

Bundled libraries are kept to a minimum, because every jar a module packages can collide with another
module's copy. **`nimbus-jose-jwt` (9.48) is the only third-party jar the omod ships**. Verified with
`mvn dependency:list`. Token verification needs it and the platform does not provide it. Everything
else, Caffeine and Lombok included, is `provided`.

## Install

```bash
mvn clean install
cp omod/target/smartonfhir-2.0.0-SNAPSHOT.omod ~/openmrs/modules/
```

Requires JDK 17 or newer to build. Then configure it. An unconfigured module starts and logs warnings and
errors saying what is missing. The discovery document then answers `503`, bearer tokens are refused
and no launch can complete. The app registry at `/ws/rest/v1/smartapp` still works, so apps can be
registered before the authorization server is configured.

## Configuration

Everything is a runtime property. There are no configuration files of this module's own: a deployment
configures it the way it configures OpenMRS, in `openmrs-runtime.properties`, and a container needs no
volume for any of it. A misspelled property is not applied, and nothing reports it.

### 1. `smart.issuer` and the rest: the authorization server

`smart.issuer` and `smart.audience` are both **required**. Without both, nothing is served: the
discovery document is withheld rather than answered with guesses, and tokens are refused rather than
verified against something the deployment never chose.

```properties
smart.issuer=https://keycloak.example.org/realms/openmrs
smart.audience=https://openmrs.example.org/openmrs/ws/fhir2/R4
smart.advertised.jwks.uri=https://keycloak.example.org/realms/openmrs/protocol/openid-connect/certs
smart.allowed.clock.skew.seconds=30
```

| property | meaning |
|---|---|
| `smart.issuer` | The authorization server's issuer identifier. A token whose `iss` differs is rejected. |
| `smart.audience` | This FHIR server's base URL, as an app names it in the SMART `aud` parameter. A token must carry it in `aud`. |
| `smart.jwks.uri` | Where this server fetches signing keys. Defaults to the issuer's advertised `jwks_uri`. |
| `smart.advertised.jwks.uri` | What apps are *told*, for when that differs from `smart.jwks.uri`. |
| `smart.username.claim` | The claim naming the OpenMRS user. Defaults to `preferred_username`. |
| `smart.allowed.clock.skew.seconds` | Skew tolerated on `exp` and `nbf`. Defaults to 10. A value that is not a whole number of zero or more is refused, and the default stands. |
| `smart.signature.algorithms` | Space-separated signature algorithms accepted on access tokens. Defaults to the asymmetric ones, `RS256` to `PS512`. A symmetric algorithm named here is ignored, and if nothing asymmetric is left the default stands. |
| `smart.discovery.timeout.seconds` | How long to wait on the issuer's discovery document, for the connection and again for the read. Defaults to 10; from 1 to 2147483. |
| `smart.jwks.cache.seconds` | How long fetched signing keys are cached. Unset or 0 keeps the nimbus default of five minutes; a value under 45 is raised to 45. |
| `smart.authorization.endpoint`, `smart.token.endpoint`, `smart.revocation.endpoint`, `smart.end.session.endpoint` | Optional. Derived from the issuer using Keycloak's paths, `<issuer>/protocol/openid-connect/*`, when absent. |
| `smart.registration.endpoint` | Optional, and never derived. Advertised as `registration_endpoint` only when set. |
| `smart.introspection.endpoint` | Optional, and never derived. Introspection needs a confidential client; advertising a derived one told every public app about an endpoint it would be refused. State it only where such a client exists. |

`smart.advertised.jwks.uri` exists for the case where the authorization server has two names: this
module fetches keys server-to-server and may use a container-internal address, while an app reads the
discovery document from outside and needs one its browser can resolve.

### 2. `smart.launch.secret`: the launch signing secret

A base64 secret shared with the authorization server, used to sign the launch tokens the two exchange.
Without a usable key no launch can complete, and the module says so rather than proceeding.

```properties
smart.launch.secret=<base64, at least 256 bits>
```

Generate one with:

```bash
openssl rand -base64 32
```

Keep it out of anything you commit. On the reference application image it is
`OMRS_EXTRA_SMART_LAUNCH_SECRET`, which is where a secret belongs rather than in a file beside the code.

### 3. The launchable apps

Which apps may be launched from a chart, and where each one's launch is sent. A launch names an app by
uuid and the address is looked up server-side; **an app this deployment has not registered cannot be
launched at all.** That is the point: the launch URL used to come from a request parameter, which made
the launch endpoint an open redirector for single-use launch handles.

Apps live in the database, not in configuration, and are managed over REST at
`/ws/rest/v1/smartapp`:

```bash
curl -u admin:Admin123 -X POST http://localhost/openmrs/ws/rest/v1/smartapp \
  -H 'Content-Type: application/json' \
  -d '{"name":"Growth Chart",
       "description":"Plots weight and height against WHO reference curves",
       "launchUrl":"https://growth.example.org/launch",
       "clientId":"growth-chart",
       "launchContext":"patient"}'
```

`name` and `launchUrl` are required. `launchContext` is `patient` (the default) or `encounter`, and a
registration naming anything else is refused. `clientId` is recorded so a deployment can tell which
Keycloak registration an app belongs to; the launch does not use it, since the app presents its own.

A registration that could not be launched is refused with `400` rather than stored: no name, no launch
URL, a launch URL that is not `http` or `https`, an unknown launch context, or a name another app
already holds. So an app never appears in a chart menu and then fails when chosen.

Reading the list needs *Get SMART Apps*; registering, editing and retiring need *Manage SMART Apps*.
`GET` with no `includeAll` omits retired apps, so retiring one takes it out of the menu while keeping
the record.

This module grants neither privilege to any role. OpenMRS creates them on startup. Who then holds them
depends on what else the deployment runs:

- **With the EMR API module (emrapi), as on the reference application,** both privileges are granted
  for you. emrapi adds every API privilege to *Privilege Level: Full*, and every one outside its own list
  of unsafe privileges to *Privilege Level: High*, each time OpenMRS starts. Neither SMART privilege is on
  that list, so *Privilege Level: High* holds both, and so does every role that inherits from it,
  clinical roles included. A clinician can then not only launch apps but also register one or change
  where its launch is sent. Removing *Manage SMART Apps* from *Privilege Level: High* does not last,
  since emrapi adds it back at the next start. This is emrapi's behaviour and not in this module's
  control.
- **Without emrapi,** nobody holds either privilege on a fresh install, so only a superuser can read the
  registry and a clinician sees no launch action at all. Grant *Get SMART Apps* to the role your
  clinicians hold, over REST or, where the legacy admin UI is installed, under **Administration -> Manage
  Roles**. A user picks the change up at their next login, since roles are read when they authenticate.

Over REST, the `privileges` you send replace the role's own, so read them first and send them back with
the new one:

```bash
curl -u admin:Admin123 'http://localhost/openmrs/ws/rest/v1/role/<role uuid>?v=custom:(privileges:(name))'
curl -u admin:Admin123 -X POST http://localhost/openmrs/ws/rest/v1/role/<role uuid> \
  -H 'Content-Type: application/json' \
  -d '{"privileges":[{"name":"<a privilege it already holds>"},{"name":"Get SMART Apps"}]}'
```

*Manage SMART Apps* is what allows an app to be registered or pointed at a different launch URL, so a
role that holds it can decide where a launch is sent.

The database rather than configuration because a registry that needs a restart to change is a registry
nobody maintains: runtime properties are read once at startup, and five keys per app does not scale
past a demonstration.

#### Where a launch picks its patient

`smart.launch.patientSelectionRoute` is the frontend route a launch that needs a patient chosen is sent
to, under the webapp's context path. It defaults to `/spa/smart/select-patient`, the route the SMART app
launch frontend module registers. Its name is matched ignoring case, since the reference application
image lower-cases what it maps.

#### When an app does not appear

A registration that cannot be launched is refused when it is made, so most mistakes are a `400` on the
POST rather than a silent absence:

| response | what it means |
|---|---|
| `400` *A SMART app needs a name* / *needs a launch URL* | A required field was missing or blank. |
| `400` *must be an http or https URL* | A launch URL a browser cannot be sent to. |
| `400` *is already registered* | Another app holds that name. The message says so when the holder is retired, since a retired app is absent from the list you just read. |
| `400` *launch context must be* | Something other than `patient` or `encounter`. |
| `403` on the POST | The user lacks *Manage SMART Apps*. |
| `403` on the `GET`, or no launch action in the chart | The user lacks *Get SMART Apps*. Grant it to their role, as *3. The launchable apps* describes. |
| Registered, but the chart menu is empty | The frontend module has to be in the app shell, which is decided when the frontend image is built. |

### 4. Register the bearer scheme

In `openmrs-runtime.properties`. Without this, every FHIR request carrying a SMART token answers `401`
with nothing to say why:

```properties
authentication.scheme=smartbearer
authentication.scheme.smartbearer.type=org.openmrs.module.smartonfhir.web.smart.SmartBearerTokenAuthenticationScheme
```

The id is yours to choose. What has to match is the id in `authentication.scheme=<id>` and in every
`authentication.scheme.<id>.*` key, and the authentication module matches those keys case-sensitively.
The id inside the credentials is never used to route: `DelegatingAuthenticationScheme.authenticate()`
asks for the configured scheme with no argument, so it need not equal the `smartBearer` that
`SmartBearerTokenFilter` puts there. Lower case is the safer choice, since these keys can then come from
`OMRS_EXTRA_*`, which lower-cases what it maps. They are the only authentication properties this module
needs. It asks for no whitelist, and while it is the active scheme the authentication module's filter
does not read `authentication.whiteList`.

**This makes the scheme primary for every `Context.authenticate` call in the deployment, not only for
SMART ones.** The authentication module has one scheme, chosen by that property, and does not route by
credential type, which is the only reason this module needs the slot at all. Non-SMART credentials are
passed on:

```properties
# The scheme to hand anything that is not a SMART token. Optional.
authentication.scheme.smartbearer.config.delegate=<the id of your previous scheme>
```

Unset, the delegate is a plain `UsernamePasswordAuthenticationScheme`, which is exactly what the
authentication module itself falls back to when `authentication.scheme` is blank, so a deployment that
had not configured a scheme loses nothing. **A deployment that had one must name it here**, or setting
`authentication.scheme` to this scheme silently replaces it with username and password.

**The delegate keeps a scheme's credential check, not its web login.** The authentication module's
filter drives the login page, the second factor, the challenge redirects and `authentication.whiteList`
only while the active scheme is a `WebAuthenticationScheme`. This scheme is not one, so once it is
active the filter does none of that, whatever the delegate is. The login schemes the authentication
module ships at 2.3.0, basic and two-factor among them, are `WebAuthenticationScheme`s, so a
deployment that relied on one for interactive login or a second factor loses that enforcement. A
`BasicWebAuthenticationScheme` delegate still accepts a username and password passed to
`Context.authenticate`. A `TwoFactorAuthenticationScheme` delegate refuses them, so that login fails.

None of this is required by SMART App Launch. The specification asks that the FHIR server accept a
bearer token and enforce scopes; how a token becomes an OpenMRS principal is this module's business, and
going through `Context.authenticate` is what gives a request a real `UserContext`, its privileges and its
audit trail rather than a session assembled by hand.

### Configuring from the environment

A container sets the same runtime properties through its environment, so no file need be written
into a volume. In `openmrs-runtime.properties` they read:

```properties
smart.issuer=https://keycloak.example.org/realms/openmrs
smart.audience=https://openmrs.example.org/openmrs/ws/fhir2/R4
smart.jwks.uri=http://keycloak:8080/realms/openmrs/protocol/openid-connect/certs
smart.advertised.jwks.uri=https://keycloak.example.org/realms/openmrs/protocol/openid-connect/certs
smart.username.claim=preferred_username
smart.launch.secret=<base64, at least 256 bits>
```

The reference application image maps environment variables onto these, so no properties file need be
edited by hand: it takes every variable named `OMRS_EXTRA_<NAME>`, drops the prefix, lower-cases the
rest and turns `_` into `.`, then turns any resulting `..` back into `_`. So `OMRS_EXTRA_SMART_ISSUER`
arrives as `smart.issuer`, and a property that genuinely contains an underscore is written `__`.

`smart.issuer` and `smart.audience` are both required. A missing one, or a value refused as out of
range, is logged at WARN or ERROR when the module starts, and those lines appear at OpenMRS's default
log levels. When the configuration is usable, the module also logs which properties it applied:

```
SMART on FHIR configured for issuer https://... and audience https://..., from smart.issuer, smart.audience, smart.advertised.jwks.uri
```

That line is INFO, and OpenMRS logs `org.openmrs` at WARN by default, so it is not written. Adding
`org.openmrs.module.smartonfhir:info` to the `log.level` global property did not bring it back on
OpenMRS 2.8.8: that setting was not yet applied when the module started. To confirm a configuration,
read the discovery document instead, as *Check it came up* describes.

This module reads no configuration file, so there is no second place to look and no layering rule to
remember. That was not always true: the authorization server used to be `config/smart-oauth2.json` with
properties overriding individual keys, and the launch secret `config/smart-secret-key.json`. Both are
gone, along with the volume a container needed to supply them.

The launchable apps are **not** among these. They live in the database, so registering one
is a REST call rather than a variable, and takes effect without a restart.

**A property outlives the variable that set it.** The image merges what it derives into
`{data directory}/openmrs-runtime.properties`. Where both name a key, the environment's value wins; a
key the environment does not name keeps the value in the file. So deleting a variable from the
environment and recreating the container leaves the property sitting on the data volume. To remove one,
delete its line from that file. This is the image's behaviour rather than the module's.

**Changing any of these needs a restart.** OpenMRS reads the runtime properties into memory once at
startup and never re-reads the file, so no module can pick up an edit while running.

### Check it came up

```bash
curl -s https://openmrs.example.org/openmrs/ws/fhir2/R4/.well-known/smart-configuration | jq .
```

A `503` means the configuration was not usable. Check the log for the WARN or ERROR line written at
startup. A `200` should name your issuer, and its `capabilities` should list `launch-standalone`.

A `200` confirms `smart.issuer` and `smart.audience` and nothing more. A missing, malformed or short
`smart.launch.secret` still gets a `200`, and every launch then fails. A missing secret is logged at
WARN when the module starts and a malformed one at ERROR; a short one is logged at ERROR only when a
launch tries to use it.

## Endpoints this module adds

| | |
|---|---|
| `GET <fhir base>/.well-known/smart-configuration` | The discovery document. Public. Also served directly at `/ms/smartConfig`. |
| `/ws/rest/v1/smartapp` | The registered apps, as a REST resource: `GET` the list a chart menu reads, `POST` to register, `DELETE` to retire. `GET` needs *Get SMART Apps*; writing needs *Manage SMART Apps*. The default representation omits each app's launch URL and client id. |
| `GET /ms/smartEhrLaunchServlet?appId={uuid}&patientId=&visitId=` | Starts an EHR launch, the app named by its uuid. Takes `patientId` for an app whose launch context is `patient`, and `visitId` for one whose context is `encounter`; a `patientId` sent with a visit must be that visit's patient. Requires a session and *Get SMART Apps*, and the clinician must be able to read that patient or visit, or the launch answers `403`. An unknown or retired `appId` answers `404`; a missing or unknown patient or visit answers `400`. Redirects to the app's `launchUrl` with `iss` and `launch` appended. |
| `GET /ms/smartPatientSelection?token=[&appName=]` | Where the authorization server sends a launch that needs a patient chosen. Authenticates from the launch token, then redirects to the picker at `smart.launch.patientSelectionRoute`. An `appName` is passed through so the picker can name the app asking. |
| `GET /ms/smartLaunchOptionSelected?token=&patientId=` | Records the clinician's choice, signs it, and hands back to the authorization server. |
| `GET /ms/smartAccessConfirmation?token=&launch=` | Where the authorization server sends an EHR launch. Renders nothing: it redeems the launch handle, signs who is launching and for which patient, and redirects back to the authorization server with that token. Also reached at `/smartonfhir/smartAccessConfirmation`. |
| filter on `/ws/fhir2`, `/ms/fhir2Servlet` and `/ms/fhir2R3Servlet` | Verifies a `Bearer` token and authenticates the request. |
| filter on `/ws/fhir2` | Adds the CORS headers the FHIR API needs. |

## How a launch works

Two servers are involved, and **no step of a launch passes between them directly**. Everything a
launch carries goes through the clinician's browser as a series of redirects. Keycloak decides who the
user is and what an app may see; OpenMRS holds the patient data and vouches for who is signed in.

OpenMRS does reach the authorization server on one back channel, outside any launch: it fetches the
signing keys a bearer token is verified against, and reads the issuer's discovery document to locate
them unless `smart.jwks.uri` names them outright. A deployment that blocks that outbound connection
gets a module that refuses every bearer token.

There are two ways an app can start.

| | Starts from | Does the clinician log in? |
|---|---|---|
| **EHR launch** | A patient's chart in OpenMRS | No. They are already signed in, and OpenMRS vouches for them. |
| **Standalone launch** | The app itself, opened cold | Yes, at Keycloak, with their OpenMRS password, unless the browser already holds a Keycloak session. |

### EHR launch: from a patient's chart

The clinician is looking at Betty Williams and clicks **Launch an app**. The app opens, already
showing Betty. No password, no patient search.

```mermaid
sequenceDiagram
    autonumber
    actor C as Clinician
    participant O as OpenMRS
    participant A as SMART app
    participant K as Keycloak
    participant F as FHIR API

    C->>O: Clicks "Launch an app" on Betty's chart
    Note over O: Issues a one-time handle,<br/>remembering: doctor + Betty
    O-->>A: Opens the app, passing iss + launch
    A->>K: Asks to be authorised (PKCE, aud)
    K-->>O: "Who is this?": come back with {APP_TOKEN}
    Note over O: Reads its own session cookie:<br/>this is doctor
    O-->>K: A signed token: "doctor, looking at Betty"
    K-->>A: An authorisation code
    A->>K: Trades the code for a token
    K-->>A: Access token, plus Betty's id
    A->>F: GET /Patient/{Betty} with the token
    F-->>A: Betty's record
```

Reading that in words:

**Steps 1–2. OpenMRS starts the launch.** The chart calls `/ms/smartEhrLaunchServlet`, naming the app
and the patient. The module writes down "doctor is launching this app for Betty", hands back a random
one-time **handle**, and opens the app with two things only: `iss` (which FHIR server) and `launch`
(the handle). The app is told nothing about the patient yet.

**Step 3. The app asks Keycloak for permission.** A standard OAuth2 request, plus the handle it was
given.

**Steps 4–5. Keycloak asks OpenMRS who this is.** This is the part unique to an EHR launch. Instead of
showing a login form, Keycloak sends the browser back into OpenMRS with a **blank to fill in**. The
request arrives carrying the OpenMRS session cookie, so the module already knows who is signed in. It
signs a short-lived token saying "this is doctor, and the patient is Betty", and sends the browser back
to Keycloak with it.

Keycloak checks the **signature**, not the session. Both sides hold the same secret, so a valid
signature is proof the message came from OpenMRS.

**Steps 6–8. The app gets its token.** Keycloak issues an authorisation code, the app trades it for an
access token, and the response includes Betty's id as *launch context*.

**Steps 9–10. The app reads the record** from the FHIR API, using the token as a bearer credential.

<details>
<summary>The actual HTTP trace, if you want to follow along</summary>

Six responses, captured from a running stack. Each `302` means "go here next", and the browser follows
automatically. Values are redacted; the shape is real.

```http
302 /openmrs/ms/smartEhrLaunchServlet?appId=64b26639-…&patientId=c3ab5d9b-…
302 http://localhost:3000/?iss=…%2Fws%2Ffhir2%2FR4&launch=<handle>
302 …/openid-connect/auth?client_id=smartClient&response_type=code&aud=…&code_challenge_method=S256&launch=<handle>
302 /openmrs/smartonfhir/smartAccessConfirmation?token=…%26app_token%3D%7BAPP_TOKEN%7D&launch=<handle>
302 …/realms/openmrs/login-actions/authenticate?session_code=…&app_token=<signed token>
200 http://localhost:3000/?state=…&code=<authorisation code>
```

The fourth line looks worst because it carries a whole URL inside a parameter. Decoded, it is Keycloak
saying *"send the browser back to this address, and put your token where `{APP_TOKEN}` is"*.

A step-by-step version with screenshots lives in the
[distribution repository](https://github.com/mherman22/openmrs-distro-smartonfhir/blob/main/docs/ehr-launch.md).

</details>

<details>
<summary>What the signed token contains, and the code that makes it</summary>

Its shape, as `SmartAccessConfirmation` builds it:

```json
{ "alg": "HS256" }
{ "sub": "doctor", "patient": "c3ab5d9b-…", "fhirUser": "Practitioner/…", "iat": 1786648219, "exp": 1786648519 }
```

An encounter launch adds `visit`, the visit's uuid. `fhirUser` names the clinician's active provider
record, the one with the lowest id when there are several, or else their user account, which FHIR2 also
serves as a `Practitioner`. It is left out when the clinician's providers cannot be read. The token
from a standalone launch, signed by `SmartLaunchOptionSelected`, carries `patient` and `fhirUser` the
same way but no `sub`.

Five minutes, signed with the secret shared with Keycloak. Keycloak's side leaves the blank:

```java
// SmartLaunchAccessAuthenticator, in the Keycloak plugin
final String actionUrl = context.getActionUrl(context.generateAccessCode()).toString();
final String submitUrl = actionUrl + (actionUrl.contains("?") ? "&" : "?") + "app_token={APP_TOKEN}";
```

and OpenMRS fills it:

```java
// SmartAccessConfirmation
SmartSession smartSession = new SmartLaunchContextService()
        .redeem(launchId, SmartLaunchContextService.identify(user));   // one use, by its owner only

JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
        .subject(SmartLaunchContextService.identify(user));            // system_id when there is no username

if (smartSession.getPatientUuid() != null) {
    claims.claim(PATIENT_NAME, smartSession.getPatientUuid());
}
if (smartSession.getVisitUuid() != null) {
    claims.claim(VISIT_NAME, smartSession.getVisitUuid());
}

claims.claim(FHIR_USER_NAME, SmartFhirUser.reference(user));          // Nimbus leaves a null one out
```

`identify()` falls back to `system_id` because OpenMRS's own `admin` account has no username. Sign a
token with a null subject and the launch fails later with "names no user".

</details>

<details>
<summary>Why no login form appears, and how to make one appear</summary>

The realm the distribution ships tries alternatives in order and stops at the first that works:

```
SMART browser flow
  REQUIRED     smart-audience-validator          ← aud is always checked
  REQUIRED     SMART authentication
                 ALTERNATIVE  smart-access-authenticator    ← OpenMRS vouching, by app_token
                 ALTERNATIVE  auth-cookie                   ← an existing Keycloak session
                 ALTERNATIVE  SMART forms  →  smart-username-password-form, smart-application-authenticator
```

An EHR launch carries a handle, so `smart-access-authenticator` handles it, even when a Keycloak session
already exists, and the forms are never reached. A standalone launch has no handle, so that
authenticator steps aside, and the form runs unless `auth-cookie` finds a Keycloak session first.

After any launch, Keycloak leaves a `KEYCLOAK_IDENTITY` cookie. A standalone launch in that browser is
then accepted by `auth-cookie`. It skips the login form and the patient picker, which sits behind the
forms, and the app receives the patient the earlier launch chose, as
[known gaps](#known-gaps-in-this-repo) describes. To see the login form and the picker while developing, use
a private window.

Keep `smart-access-authenticator` ahead of `auth-cookie`. With the cookie first, a second EHR launch in
the same browser gets the previous launch's patient, as [known gaps](#known-gaps-in-this-repo) describes.

Do **not** try to force a prompt by disabling the vouching authenticator. It is the only thing that
redeems the handle, so the clinician would log in and the app would then receive no patient.

</details>

### Standalone launch: the app opened cold

Nobody is signed in, and no patient has been chosen, so both have to happen.

This sequence runs only in a browser with no Keycloak session. After an earlier launch in the same
browser, Keycloak skips both the login form and the picker, and the token response carries the earlier
launch's patient. See [known gaps](#known-gaps-in-this-repo).

```mermaid
sequenceDiagram
    autonumber
    actor C as Clinician
    participant A as SMART app
    participant K as Keycloak
    participant O as OpenMRS
    participant P as Patient picker

    A->>K: Asks to be authorised (PKCE, aud)
    K->>C: Shows a login form
    C->>K: OpenMRS username and password
    Note over K: Checked against the OpenMRS<br/>user table, not a copy
    K-->>O: Sends the clinician to choose a patient
    Note over O: Turns the launch token<br/>into a session
    O-->>P: Opens the picker, session in place
    C->>P: Searches and picks a patient
    P-->>O: Reports the choice
    Note over O: Signs it, then ends the session<br/>the launch created
    O-->>K: Hands the choice back
    K-->>A: Authorisation code, then a token with the patient
```

Two things here are less obvious than they look.

**Credentials are the clinician's own OpenMRS password.** Keycloak reads the OpenMRS user table through
a federation provider, so there is one account and one place to disable it.

**The launch cannot land on the picker's web address directly.** The O3 app shell refuses to render any
page until a session exists, and redirects to the login page instead, which throws away the launch
token in the URL. So Keycloak is pointed at a small OpenMRS endpoint that creates the session first,
then forwards to the picker.

<details>
<summary>The redirect that made this necessary</summary>

```java
// SmartPatientSelectionServlet: reached only after the filter authenticated from the token
StringBuilder target = new StringBuilder(request.getContextPath()).append(patientSelectionRoute())
        .append("?token=").append(URLEncoder.encode(token, StandardCharsets.UTF_8.name()));
response.sendRedirect(target.toString());
```

Not `encodeRedirectURL`, which would append the session id to the address bar.

This bug passed a complete `curl` walk while failing in every browser, because `curl` never runs the
app shell. If a test harness cannot see a class of bug, it is not evidence.

</details>

## Reading data with the token

Once launched, the app calls the FHIR API with the access token:

```bash
curl -H "Authorization: Bearer $ACCESS_TOKEN" \
     https://openmrs.example.org/openmrs/ws/fhir2/R4/Patient/$PATIENT_ID
```

The token is proof for **one request**, not a login. The module authenticates the request, serves it,
and logs out again.

There are two different `401`s, and telling them apart saves time:

| What you sent | What comes back | Who refused |
|---|---|---|
| No `Authorization` header | `401` with an HTML body | OpenMRS itself. This module never saw the request. |
| `Authorization: Bearer <bad token>` | `401` with `WWW-Authenticate: Bearer error="invalid_token"` | This module's filter. |

<details>
<summary>What the module checks, and what a real token looks like</summary>

A real access token, decoded:

```
alg=RS256, kid=tURRzsLE7oUF…
claims: aud, azp, exp, iat, iss, jti, patient, preferred_username, scope, sid, typ
aud   : http://localhost/openmrs/ws/fhir2/R4
scope : openid launch profile fhirUser patient/Patient.rs
patient: <the launch's patient uuid>
preferred_username: doctor
```

`preferred_username` is what names the OpenMRS user. A token can verify perfectly and still name
nobody, so the module logs that case with the remedy.

```java
processor.setJWSKeySelector(new JWSVerificationKeySelector<>(permittedAlgorithms(config), keySource));
List<String> required = Arrays.asList("exp", "iss", "aud");
JWTClaimsSet expected = new JWTClaimsSet.Builder().issuer(config.getIssuer()).build();
DefaultJWTClaimsVerifier<SecurityContext> verifier =
        new DefaultJWTClaimsVerifier<>(config.getAudience(), expected, new HashSet<>(required));
verifier.setMaxClockSkew(config.getAllowedClockSkewSeconds());
```

- **Asymmetric signatures only.** Accepting an HMAC would mean accepting a token signed with a secret
  this module also holds. `smart.signature.algorithms` can narrow the list but cannot add a symmetric
  algorithm to it.
- **`exp` is required**, not merely honoured when present.
- **`aud` is membership, not equality** (RFC 7519 §4.1.3). Keycloak issues multi-audience tokens, and
  exact matching rejected them.

</details>

> **The patient is in the token response and in the access token.** SMART 2.x hands launch context to
> the app beside the access token. The realm's mappers also write `patient` into the access token, and
> `encounter` on an encounter launch, so the FHIR server receives them with the token. The
> module reads them and does nothing with them, as listed under [known gaps](#known-gaps-in-this-repo).

## Other decisions worth knowing

The launch and token mechanics are in [How a launch works](#how-a-launch-works) and
[Reading data with the token](#reading-data-with-the-token); these are the rest.

**The authentication scheme is not a Spring component.**
`Context.setAuthenticationScheme()` resolves `getBean(AuthenticationScheme.class)`, which permits
exactly one bean. Registering ours as `@Component` silently disabled the authentication module with
`Multiple authentication schemes overrides`. `webModuleApplicationContext.xml` therefore excludes
`AuthenticationScheme` from the component scan, and the scheme is registered through the authentication
module's configuration instead: `AuthenticationConfig.getAuthenticationScheme()` reads
`authentication.scheme`, then instantiates `authentication.scheme.<id>.type` reflectively and calls
`configure()` with the `…config.*` subset. Nothing in this module reads those properties.

**The scheme is deliberately not a `WebAuthenticationScheme`.**
The authentication module's filter is mapped to every URL, but it collects credentials, redirects to a
login page and consults `authentication.whiteList` only when the active scheme extends that base; for any
other scheme it passes the request straight down the chain. This scheme has no interactive login to
drive: the bearer header is read by `SmartBearerTokenFilter`, scoped to the FHIR paths. It did extend
that base once, returning no credentials and a null challenge URL on the assumption that a null
challenge URL reads as "carry on". It does not: the filter falls through to the whitelist and, for
anything not listed, calls `sendRedirect(null)`, which was measured as a redirect loop on the OpenMRS
root. That is why registering this scheme used to require `authentication.whiteList=/*`. Switching the
module's gatekeeping off for the whole webapp to accommodate a scheme that never wanted it on. It now
implements `ConfigurableAuthenticationScheme`, which is all the module needs to instantiate and
configure it, and asks nothing of the whitelist. What the base class did around authentication is kept:
a SMART authentication is still reported to the login record the module logs its `AUTHENTICATION_*`
events from.

**A launch that completes or is refused does not leave a session behind.**
A standalone launch must sign the clinician in so they can search for a patient. That session used to
outlive the launch, leaving the browser holding a privileged session no visible logout would end; on a
shared workstation, the next person's session. `SmartLaunchOptionSelected` and `SmartAccessConfirmation`
now end it when they finish, whatever the outcome, and the bypass filter ends it on a request to one of
its mapped paths that is not in its `validUrls`. Each ends a session only when the bypass filter created
it, identified by a marker. A clinician already signed in keeps their own session, which predates the
launch and is not the launch's to end. A launch abandoned at the patient picker reaches none of these,
and its session stays; see [known gaps](#known-gaps-in-this-repo).

**Ending it does not invalidate the session container.**
`Context.logout()` and remove the marker; do **not** call `session.invalidate()`. Invalidating leaves
the browser holding a cookie for a session that no longer exists, and OpenMRS then answers `401` with
an HTML error page to the next request presenting it, including the session endpoint the frontend
polls, which expects `200` with `authenticated: false`.

**The discovery document is a contract, not a wish list.**
`SmartConfigServlet.CAPABILITIES` leaves out what this module does not do. The `permission-*` entries
are absent because granted scopes are not enforced, and `context-standalone-encounter` because a
standalone launch has no visit picker and answers an encounter launch with `501`. An app that trusts a
capability we do not implement fails in a way that looks like the app's fault.

**`end_session_endpoint` is advertised.**
Without it an app has no discoverable way to log anyone out, and ending the OpenMRS session alone leaves
the authorization server's session intact: the next launch in that browser is granted **silently, as
whoever launched last**. A standalone launch also receives the patient that earlier launch chose.

**Configuration is runtime properties, not global properties.**
Read once at startup through holders. The authorization server's identity is deployment configuration,
not something to edit in a running system's settings UI.

**Signature checks are skipped only where nothing rests on the answer.**
`SmartLaunchTokens.readUnverifiedClaims` exists because the authorization server's action token is
signed with a key this module does not hold. It reads `launchType`, which only decides whether to ask
for a visit. The nested token that establishes *who the user is* is verified against the shared secret.

**User lookup runs under a proxy privilege.**
`getUserByUsername` is `@Authorized("Get Users")`, so during authentication, before anyone is
authenticated, it threw and made a real user look nonexistent. The lookup is wrapped in
`addProxyPrivilege`/`removeProxyPrivilege` with the removal in a `finally`.

**The bypass filter keeps two lists that must agree.**
Its servlet mappings decide which requests it sees; its `validUrls` init-param decides which of those
may present a launch token. A URL in only one fails silently: mapped but not valid means the token is
refused, valid but not mapped means the filter never runs. `ModuleResourcesTest` checks that every
`validUrls` entry is mapped, though not that every mapping is in `validUrls`, and that the filter never
sits in front of the session endpoint O3 logs in through.

**`javax.servlet`, not `jakarta.servlet`.** OpenMRS 2.8.x runs on Tomcat 9. Do not "modernise" this.

## Known gaps in this repo

Listed because pretending otherwise is worse. Measured against SMART App Launch 2.2.0.

- **Scopes are granted and not enforced, and no `permission-*` capability is advertised because of it.**
  Scopes are requested, granted and returned; nothing refuses a request that exceeds them, so a launched
  app acts with the privileges of the clinician who launched it. SMART is explicit that a granted scope
  is a ceiling, so advertising `permission-patient` or `permission-user` would promise a limit that is
  not kept. Enforcement belongs in FHIR2's resource providers, which expose no supported way for another
  module to contribute an interceptor.
- **A standalone launch after any earlier launch in the same browser gets that launch's patient.** The
  realm's mapper reads the patient and visit from notes on the Keycloak user session, and `auth-cookie`
  reuses that session. In the realm the distribution ships, `smart-access-authenticator` is tried
  before `auth-cookie`, so an EHR launch, which carries a handle, writes fresh context. A standalone
  launch has no handle, so it falls to `auth-cookie` ahead of the forms where the picker lives. It
  skips the login form and the picker, and the app is handed the previous launch's patient, and its
  encounter when that launch had one, with no prompt. A clinician who launches an app from Betty's
  chart and then opens a standalone app in the same browser sees Betty's record. That was measured on
  the distribution's stack. It lasts until that Keycloak session ends. Short of a change to the realm
  or the Keycloak plugin, the mitigation is to end the Keycloak session through the advertised
  `end_session_endpoint` before a standalone launch. The fix lies in the realm or the plugin, outside
  this module.
- **Launch context depends on the realm's flow order, which this module cannot enforce.** With
  `auth-cookie` ahead of `smart-access-authenticator`, an EHR launch is also satisfied by the existing
  Keycloak session, writes no context notes, and the mapper emits what the previous launch left, so an
  app launched from patient B's chart is handed patient A. That was measured. Nothing here can detect a
  realm that has been reordered.
- **A launch abandoned at the patient picker leaves a session behind.** A standalone launch opens an
  OpenMRS session at `/ms/smartPatientSelection` so the picker can search. The launch endpoints end it,
  and a clinician who closes the tab or navigates away never reaches one, so the browser stays signed in
  to OpenMRS as them until the session times out. On a shared workstation that is the next person's
  session.
- **Standalone encounter launch is refused.** The EHR encounter context is advertised as
  `context-ehr-encounter`, but a standalone launch asking for `launch/encounter` is refused with `501`,
  because choosing a visit needs a screen that went with the RefApp 2.x UI.
- **Discovery endpoints are derived Keycloak-shaped.** `SmartConfigServlet` falls back to
  `/protocol/openid-connect/*` when the configuration does not state them. Reading the issuer's own
  discovery document is the correct answer.
- **Launch handles live in one JVM.** They are held in a per-node cache, so a clustered deployment
  needs sticky sessions or a launch can fail with "Unknown launch" after a redirect lands elsewhere.
  Sticky sessions are already required, since OpenMRS does not replicate the HTTP session either. The
  platform's cache manager is not a fix: its clustered configuration is an invalidation cache, which
  shares evictions rather than values.
- **Launch context in the access token is read and not used.** The realm's `smart patient context`
  and `smart encounter context` mappers set `access.token.claim = true`. So the access token carries
  `patient`, and `encounter` on an encounter launch. `SmartAccessTokenVerifier` reads both into
  `SmartAccessToken`, and no code outside the tests reads them back. Holding a bearer request to the
  launch's patient is part of the gap named **Scopes are granted and not enforced**.
- **`introspection_endpoint` is no longer advertised by default.** Introspection requires client
  authentication, and the app this project ships is a public client, which Keycloak answers `403
  {"error":"invalid_request","error_description":"Client not allowed."}`. The endpoint used to be
  derived from the issuer, so every app could discover one and none could use it. It is now advertised
  only where a deployment sets `smart.introspection.endpoint`, which is the case
  where a confidential client exists to authenticate to it. `revocation_endpoint` is still derived and
  has not been measured against a public client.
- **The launch token is decoded twice.** `SmartLaunchTargets.decodeLaunchTarget`, which both launch
  servlets and the bypass filter call, runs `URLDecoder.decode` on a value the container already
  decoded. It is load-bearing, since the `{APP_TOKEN}` placeholder only appears after the second pass,
  and preserved deliberately, because the chain is verified end to end around it.

## Testing

```bash
mvn clean install
```

`api` tests cover launch-token signing and verification, the access-token verifier's accept/reject
matrix (smuggled audiences, clock skew, missing `exp`, non-permitted algorithms), and launch-handle
entropy, single use and ownership.

`omod`'s `ModuleResourcesTest` covers what the compiler cannot: that every XML resource parses, that no
comment contains `--` (which XML forbids, and which once stopped this module and took all 31 modules of
the reference application down with it, leaving REST answering 404), that only dependencies it ships are
required, and that every URL on which the bypass filter accepts a launch token is mapped to it.

Two habits worth keeping when adding tests here. **A test must be able to fail**: every guard in this
repository has been mutation-checked by reintroducing the defect and watching the test fail. Two
assertions written during this work were vacuous and only found that way. And **test through a path
that can see the failure**: the standalone launch once passed a full `curl` walk while being completely
broken in every browser, because `curl` never runs the app shell.

Write tests in given/when/then order, prefer `assertThat` with a Hamcrest matcher where it reads better
than an equality assertion, and name the test after the behaviour rather than the method: a failure
should be legible without opening the file.

## Contributing

Change only what the task requires; match the surrounding style even where you would write it
differently. Remove the imports and helpers *your* change orphaned, and leave unrelated dead code alone
and mention it instead. Comments earn their place by explaining why an obvious alternative is wrong, not
by restating the code.

Every source file carries the header from [license-header.txt](license-header.txt); add it to new files
with:

```bash
mvn com.mycila:license-maven-plugin:format
```

## License

[MPL 2.0 with Healthcare Disclaimer](LICENSE).
