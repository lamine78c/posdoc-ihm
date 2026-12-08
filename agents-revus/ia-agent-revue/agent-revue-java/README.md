# Revue de code IA des merge requests

Ce dossier contient l'outil de revue de code automatique des merge requests de `posdoc-ihm-be`.
Il s'appuie sur l'**IA Factory** (modèle Qwen hébergé en interne) : **le code ne sort pas du SI**.

À chaque MR, un commentaire « 🤖 Revue IA » est posté (puis mis à jour à chaque nouveau commit)
avec les problèmes repérés, classés par sévérité. **C'est une aide à la revue, pas un verdict** :
le relecteur humain reste seul juge, et la revue ne bloque jamais le merge.

Le script `ai_review.py` est le même que celui du front (`../agent-revue-angular/ai_review.py`) :
toute évolution doit être reportée à l'identique dans les deux dossiers. Les fichiers `.java`
reçoivent des consignes et des motifs pré-détectés propres à Java ; seuls `REVIEW_RULES.md`,
le jeu d'étalonnage et le `Jenkinsfile.revue-ia` sont propres au back.

## Contenu

| Fichier | Rôle |
|---|---|
| `ai_review.py` | Le script (Python 3, bibliothèque standard uniquement), identique à celui du front |
| `REVIEW_RULES.md` | Les règles propres au back, lues à chaque revue : **c'est ici qu'on règle l'outil** |
| `Jenkinsfile.revue-ia` | Le pipeline du job Jenkins dédié |
| `ca-interne.pem` | Certificat public de l'AC interne (connexions HTTPS depuis le conteneur Jenkins) |
| `export-ca.ps1` | Régénère `ca-interne.pem` (en cas de renouvellement de l'AC) |
| `calibration/` | Le test d'étalonnage (diff Java avec bugs cachés + réponses attendues) |

## Mise en place (une fois, avant le premier lancement)

Toutes ces étapes sont nécessaires : tant qu'il en manque une, le job échoue (voir « Dépannage »).
Valeurs propres à ce projet : projet GitLab revu `adelaide-be/posdoc-ihm/posdoc-ihm-be`, dossier de l'agent `agent-revue-java` dans le dépôt
`ia-agent-revue`, job Jenkins `posdoc-ihm-be-revue-ia`, credential `GITLAB_AI_REVIEW_TOKEN_BACK`.

### 1. Dépôt de l'outil `ia-agent-revue`

L'outil vit dans le dépôt GitLab séparé `ia-agent-revue`, dossier `agent-revue-java`. Le job Jenkins est configuré sur
**ce dépôt** : il n'extrait jamais le code de la MR (le diff et le code autour sont lus par l'API GitLab).
Une MR de `adelaide-be/posdoc-ihm/posdoc-ihm-be` ne peut donc modifier ni le script, ni les règles, ni le Jenkinsfile.
Toute évolution de l'outil passe par une MR relue sur `ia-agent-revue`, puis par la branche suivie par le job
(étape 5). Pour tester une autre branche de l'outil, changer temporairement le *Branch Specifier* du job.

### 2. GitLab : token du bot

Projet `adelaide-be/posdoc-ihm/posdoc-ihm-be` → *Settings* → *Access tokens* → *Add new token* :

| Champ | Valeur |
|---|---|
| Nom | `revue-ia` (nom affiché comme auteur des commentaires) |
| Rôle | `Reporter` |
| Scope | `api` |
| Expiration | une date explicite, **avec un rappel** avant l'échéance (voir « Exploitation ») |

Un Project Access Token ne donne accès qu'à son projet : le token du front ne fonctionne pas pour le back, et inversement.

### 3. GitLab : label

Projet `adelaide-be/posdoc-ihm/posdoc-ihm-be` → *Manage* → *Labels* → créer `no-ai-review` (désactive la revue sur une MR).

### 4. Jenkins : credentials

*Manage Jenkins* → *Credentials*, au niveau global ou dans le dossier du job (sinon le job ne les voit pas) :

| ID (exact) | Type | Contenu |
|---|---|---|
| `GITLAB_AI_REVIEW_TOKEN_BACK` | Secret text | Le token GitLab de l'étape 2 |
| `IAFACTORY_TOKEN` | Secret text | Le token IA Factory (partagé entre le front et le back : le créer une seule fois) |
| (existant, ex. `GITLAB_ID`) | Username with password | Lecture du dépôt `ia-agent-revue`, pour le checkout du job : un compte **GitLab** membre de `adelaide-be/ia-agent-revue` (rôle Reporter au moins). Pas un credential Nexus ou autre. À défaut, créer sur `ia-agent-revue` un *Project Access Token* (rôle Reporter, scope `read_repository`) et le saisir ici : utilisateur quelconque non vide, mot de passe = le token |

### 5. Jenkins : job `posdoc-ihm-be-revue-ia`

*New Item* → *Pipeline*, nom `posdoc-ihm-be-revue-ia`.

- **Build Triggers** → *Build when a change is pushed to GitLab* :
  - cocher *Opened Merge Request Events* (et *Build only if new commits were pushed to Merge Request* si l'option existe) ;
  - *Rebuild open Merge Requests* : `On push to source branch` ;
  - cocher *Comments*, avec l'expression `(?s).*/revue-ia.*` ;
  - ne pas cocher *Push Events* ;
  - *Advanced* → *Secret token* → *Generate* : noter la valeur pour l'étape 6.
- **Pipeline** → *Pipeline script from SCM* :
  - SCM `Git`, URL du dépôt **`ia-agent-revue`** (pas celle de `adelaide-be/posdoc-ihm/posdoc-ihm-be`), credential de lecture de l'étape 4 ;
  - *Branch Specifier* : la branche de référence de l'outil, ex. `*/develop` ;
  - *Script Path* : `agent-revue-java/Jenkinsfile.revue-ia` (chemin depuis la racine du dépôt Git, comme `TOOL_DIR` du Jenkinsfile) ;
  - cocher *Lightweight checkout*.

Le webhook vient du projet `adelaide-be/posdoc-ihm/posdoc-ihm-be` alors que le job extrait `ia-agent-revue` : c'est voulu. Le commit de la MR
n'appartient pas à ce dépôt et n'est pas extrait ; le Jenkinsfile le vérifie et s'arrête si c'était le cas.

Prérequis de l'agent Jenkins (label `docker`) : `git` et Docker, accès à l'image `python:3.12-alpine`
(ou à son équivalent du registry interne, à mettre dans `PYTHON_IMAGE`), flux directs vers `gitlab.altair.recouv`
et `api.iafactory.urssaf.recouv`. Plugins : GitLab, Docker Pipeline, Credentials Binding ;
Pipeline Utility Steps est facultatif (description du build).

### 6. GitLab : webhook

Projet **`adelaide-be/posdoc-ihm/posdoc-ihm-be`** (le projet revu, pas `ia-agent-revue`) → *Settings* → *Webhooks* → *Add new webhook* :

| Champ | Valeur |
|---|---|
| URL | `https://<jenkins>/project/<chemin du job>` (le chemin `/project/…`, **pas** `/job/…`), ex. `https://<jenkins>/project/posdoc-ihm-be-revue-ia` |
| Secret token | La valeur générée à l'étape 5 |
| Triggers | *Merge request events* et *Comments* cochés ; *Push events* décoché |

Tester avec *Test* → *Merge request events* : un build doit démarrer dans Jenkins.

### 7. `.gitignore` du dépôt `ia-agent-revue`

À la racine du dépôt (sorties des lancements sur poste) :

```
**/debug-*.md
**/revue*.md
**/calib*.md
!**/calibration/*.md
ai-review-report.json
__pycache__/
```

### 8. Vérifier le premier build

Sur une MR de test (ou avec un commentaire `/revue-ia`), le log du build doit contenir :

- `Obtained agent-revue-java/Jenkinsfile.revue-ia from git <sha>`, où `<sha>` est un commit de `ia-agent-revue` ;
- `Outil de revue : agent-revue-java au commit <sha> ; MR !<n> (dernier commit <sha2>)`, avec deux commits **différents** ;
- `Règles du projet chargées : agent-revue-java/REVIEW_RULES.md` ;
- `Accès à l'IA Factory : OK` ;
- puis un commentaire « 🤖 Revue IA » publié sur la MR par le compte `revue-ia`.

## Fonctionnement

1. GitLab notifie Jenkins (webhook) à l'ouverture d'une MR, à chaque nouveau commit, ou sur un commentaire `/revue-ia`.
2. Le job `posdoc-ihm-be-revue-ia` est configuré sur le dépôt `ia-agent-revue` : il extrait ce dépôt (jamais le code de la MR) et lance `agent-revue-java/ai_review.py`. Une MR de `adelaide-be/posdoc-ihm/posdoc-ihm-be` ne peut donc modifier ni le script, ni les règles, ni le Jenkinsfile. Le log du build affiche le commit de l'outil et le dernier commit de la MR (« Outil de revue : agent-revue-java au commit … ; MR !… »).
3. Le script récupère le diff de la MR et le code autour via l'API GitLab, le découpe en lots, les fait analyser par l'IA Factory, consolide le résultat et poste un commentaire unique sur la MR.

Le script ne fait rien dans ces cas : MR en draft, MR fermée ou fusionnée, label `no-ai-review`,
commit déjà analysé. Une MR trop volumineuse (plus de 15 lots) reçoit un commentaire court sans analyse.

Le journal indique toujours le fichier de règles chargé (« Règles du projet chargées : … »),
ou son absence (« ATTENTION : fichier de règles introuvable … »). Sans `REVIEW_RULES`, le script
prend le `REVIEW_RULES.md` situé à côté de lui, quel que soit le dossier courant.

## Utilisation par l'équipe

| Je veux… | Comment |
|---|---|
| Relancer la revue sans nouveau commit | Commenter `/revue-ia` dans la MR |
| Désactiver la revue sur une MR | Ajouter le label `no-ai-review` |
| Signaler une remarque fausse | Réagir 👎 sur le commentaire et proposer une ligne dans `REVIEW_RULES.md` |
| Faire relever un piège récurrent du projet | Ajouter une règle dans `REVIEW_RULES.md` (via une MR) |

## Lancer une revue depuis son poste

PowerShell, depuis le dossier `agent-revue-java` du dépôt `ia-agent-revue` :

```powershell
$env:GITLAB_URL       = "https://gitlab.altair.recouv"
$env:GITLAB_PROJECT   = "adelaide-be/posdoc-ihm/posdoc-ihm-be"
$env:QWEN_API_BASE    = "https://api.iafactory.urssaf.recouv/productionstack/v1"
$env:REVIEW_EXPERTISE = "Java 11, Spring Boot 2.7, Spring Data JPA/Hibernate 5.6, GraphQL Java Kickstart (graphql-java-tools), MapStruct, Lombok et PostgreSQL"
$env:GITLAB_TOKEN     = Read-Host "Personal Access Token GitLab (scope api)"
$env:QWEN_TOKEN       = Read-Host "Token IA Factory"
$env:MR_IID           = "123"

py ai_review.py --dry-run --out revue-123.md
```

- `--dry-run` : rien n'est posté sur la MR.
- `--out fichier.md` : la revue est écrite dans un fichier UTF-8.
- `$env:DEBUG = "1"` : affiche aussi les remarques brutes de chaque lot (diagnostic).
- Le token GitLab doit être un **Personal Access Token** (profil → Access tokens), scope `api`,
  et votre compte doit avoir au moins le rôle **Reporter** sur le projet.

Les fichiers `debug-*.md`, `revue*.md`, `calib*.md` et `ai-review-report.json` sont ignorés par le `.gitignore` du dépôt `ia-agent-revue`.

## Modifier les règles ou le script : toujours étalonner

Avant de committer une modification de `ai_review.py` ou de `REVIEW_RULES.md` (mêmes variables
`QWEN_*` et `REVIEW_EXPERTISE` que ci-dessus ; GitLab n'est pas utilisé) :

```powershell
py ai_review.py --diff-file calibration\calibration.diff --out calib-1.md
```

Comparer `calib-1.md` avec `calibration/ATTENDU.md` (7 vrais bugs, 6 pièges), sur 2 ou 3 exécutions.
Objectif : au moins 5 bugs sur 7 trouvés, au plus 1 piège signalé.
Une modification de `ai_review.py` doit aussi être étalonnée sur le front
(`../agent-revue-angular/calibration`), puisque le script est partagé.

## Réglages (variables d'environnement)

| Variable | Défaut | Rôle |
|---|---|---|
| `QWEN_MODEL` | `qwen36-35b-a3b` | Modèle de l'IA Factory |
| `REVIEW_RULES` | `REVIEW_RULES.md` à côté du script | Fichier de règles du projet |
| `REVIEW_EXPERTISE` | Angular, TypeScript, RxJS… (Jenkins : Java 11, Spring Boot 2.7…) | Domaine d'expertise du relecteur |
| `MAX_BATCHES` | `15` | Au-delà, la MR n'est pas analysée |
| `BATCH_CHARS` | `5000` | Taille d'un lot de diff |
| `PARALLEL` | `3` | Lots analysés en parallèle |
| `QUOTA_RESERVE` | `20` | Requêtes IA Factory laissées aux autres usages |
| `SKIP_LABEL` | `no-ai-review` | Label qui désactive la revue |
| `CA_BUNDLE` | — | Certificat PEM de l'AC interne (`ca-interne.pem` du dossier de l'agent, utilisé automatiquement par Jenkins) |

La liste complète est en tête de `ai_review.py`.

## Exploitation

- **Quota IA Factory** : 200 requêtes par jour (à confirmer avec l'IA Factory), **partagé avec la revue du front**.
  Une MR moyenne en consomme 4 à 6. Le script s'arrête avant d'entamer la réserve (`QUOTA_RESERVE`).
- **Suivi** : chaque build archive `ai-review-report.json` (statut, durée, tokens, nombre de remarques)
  et l'affiche dans la description du build.
- **Tokens à renouveler** : le Project Access Token GitLab expire (date fixée à sa création).
  Prévoir un rappel avant l'échéance et le remplacer dans le credential Jenkins `GITLAB_AI_REVIEW_TOKEN_BACK`.

## Dépannage

| Symptôme | Cause probable | Solution |
|---|---|---|
| `Erreur HTTP 403` sur l'API GitLab | Token sans le bon rôle (Guest) ou sans le scope `api` | Token avec scope `api` et rôle Reporter minimum |
| `Erreur HTTP 401` | Token expiré ou révoqué | Renouveler le token |
| `Erreur HTTP 404` sur le projet | `GITLAB_PROJECT` incorrect | Vérifier le chemin du projet dans GitLab (ou utiliser son id numérique) |
| `Certificat TLS … non reconnu` / `CERTIFICATE_VERIFY_FAILED` | AC interne inconnue de l'image Python | Vérifier que `ca-interne.pem` est présent dans le dossier de l'agent et à jour (le régénérer avec `export-ca.ps1`) |
| « fichier de règles introuvable » dans les logs | `REVIEW_RULES` pointe vers un mauvais chemin | Donner un chemin relatif au dossier courant, ou ne pas définir la variable |
| Stage « Revue IA » toujours ignoré | Le build ne vient pas d'un événement de MR | Vérifier le webhook GitLab (Merge request events) et le déclencheur du job |
| Commentaire « quota presque épuisé » | Quota IA Factory du jour atteint | Attendre le lendemain, ou baisser `MAX_BATCHES` |
| « réflexion trop longue » dans les logs | Lot trop dense pour le modèle | Normal ponctuellement (redécoupage automatique) ; sinon baisser `BATCH_CHARS` |
| « Le workspace contient le commit de la MR » | Le job est configuré sur le dépôt du projet au lieu de `ia-agent-revue` | *Pipeline script from SCM* : URL du dépôt `ia-agent-revue` (Mise en place, étape 5) |
| « …/ai_review.py introuvable dans le workspace » | Mauvaise branche du job, ou `TOOL_DIR` ne correspond pas à la racine du dépôt Git | Vérifier le *Branch Specifier*, puis `TOOL_DIR` dans le Jenkinsfile et le *Script Path* (Mise en place, étape 5) |
| `Could not find credentials entry with ID '…'` | Credential Jenkins absent, mal nommé, ou dans un dossier que le job ne voit pas | Créer le credential avec l'ID exact (voir « Mise en place », étape 4) |
| « Declarative: Checkout SCM » en échec, `HTTP Basic: Access denied` / `Échec d'authentification pour '…/ia-agent-revue.git/'` | Le credential du *Pipeline script from SCM* ne donne pas accès au dépôt `ia-agent-revue` (credential d'un autre outil, ex. Nexus, ou compte non membre) | Choisir dans le job un credential GitLab avec lecture sur `ia-agent-revue` (Mise en place, étape 4) ; vérifier avec `git ls-remote <url>` et ce compte |
| `MissingContextVariableException: Required context class hudson.FilePath is missing` dans *Post Actions* | Ancien Jenkinsfile (bloc `post` au niveau du pipeline) après un échec de checkout : ce n'est qu'une conséquence | Corriger d'abord l'erreur de checkout ; le Jenkinsfile actuel place le `post` dans le stage |
| Une réponse qui cite la revue IA, ou un second commentaire de revue | Versions antérieures du script | Le script ne retient que les commentaires du compte du token et relit la MR juste avant de publier : mettre à jour le dépôt `ia-agent-revue` sur la branche suivie par le job |
