# Règles de revue — front POSDOC (posdoc-ihm-fe)

## Contexte technique
- Angular 19.2 (NgModules, quelques composants standalone, `inject()` majoritaire, `@if`/`@for` et `*ngIf`/`*ngFor` coexistent), TypeScript 5.8 sans `strict`.
- Apollo Angular 10 et @apollo/client 3.13 (GraphQL), RxJS 7.8, AG Grid 33 (Enterprise), Angular Material 19, ng-bootstrap 18.
- Tests : Jasmine 3.8 / Karma ; E2E : Playwright.
- Back : Java 11 / Spring Boot 2.7 / GraphQL Java Kickstart. Il fait confiance aux en-têtes envoyés par le front (voir Sécurité).
- Le build et Sonar tournent déjà : ne pas commenter ce qu'ils détectent (compilation, typage, `any`, style, nommage, imports inutilisés).

## Faits à respecter (ne PAS signaler comme erreur)
- Apollo : `apollo.mutate()` renvoie `Observable<MutationResult<T>>` ; `apollo.query()` et `watchQuery().valueChanges` renvoient `ApolloQueryResult<T>`. Utiliser `MutationResult` pour une mutation est correct.
- Apollo est utilisé SANS cache : `fetchPolicy: 'no-cache'` sur chaque appel est la convention du projet. Ne pas proposer de cache ni d'autre `fetchPolicy`.
- Observables qui se terminent seuls (pas de fuite si non désabonnés, au plus 🟡) : `apollo.mutate()`, `apollo.query()`, `HttpClient`, `MatDialogRef.afterClosed()`, `ActivatedRoute.params/queryParams/paramMap/data` (nettoyés par le routeur), le pipe `async`.
- `@AutoUnsubscribe` (décorateur maison, `shared/decorators/auto-unsubscribe.decorator.ts`, ~150 classes) : dans `ngOnDestroy`, il appelle `unsubscribe()` sur chaque PROPRIÉTÉ de la classe qui a cette méthode, et sur chaque propriété tableau dont tous les éléments l'ont (ex. `this.subscriptions.push(obs.subscribe(...))`, `this.sub = obs.subscribe(...)`). Un abonnement rangé ainsi est libéré : ne pas le signaler.
- `takeUntilDestroyed(this.destroyRef)` est aussi accepté. Les deux conventions sont correctes : ne pas demander de passer de l'une à l'autre.
- Jasmine : `spyOn(obj, 'm')` sans `.and...` remplace la méthode et renvoie `undefined` (n'appelle PAS la vraie). Ce n'est pas un problème en soi.
- JavaScript : `?.` court-circuite toute la chaîne (`a?.b()[0].c` vaut `undefined` sans erreur si `a` est null). Ne signaler que les accès SANS `?.`.
- JavaScript : `new Set(undefined)` et `new Set(null)` créent un ensemble VIDE sans erreur ; `[...new Set(undefined)]` vaut `[]`. Seuls le spread direct d'une valeur absente (`[...undefined]`) ou `for…of` sur `undefined` plantent.
- Templates Angular : `{{ }}` et `[property]` échappent le HTML. `[innerHTML]` est ASSAINI par Angular (scripts et attributs `on*` retirés) : pas d'exécution de script possible. Seuls `bypassSecurityTrust*` et le HTML posé par le code TypeScript (voir Sécurité) contournent cette protection.
- `accueil-messages.component.ts` passe le HTML par `DOMPurify.sanitize` avant `bypassSecurityTrustHtml` : c'est correct.
- `src/test.ts` ajoute `NO_ERRORS_SCHEMA` à TOUTES les specs : un élément ou un `@Input` inconnu dans un template ne fait pas échouer un test.
- AG Grid 33 : le projet est migré. `api.setGridOption('rowData', …)`, `applyTransaction`, `setColumnsVisible` sont corrects. Ne jamais proposer `columnApi`, `setRowData` ni `gridOptions.api` (supprimés depuis la v31).
- Une faute de frappe dans un nom utilisé de façon cohérente : 🟡 au plus.
- `@ViewChild` (static: false) est résolu avant `ngAfterViewInit`, donc AVANT toute interaction utilisateur. Un callback déclenché par l'utilisateur (`valueChanges`, `(click)`, événement) peut l'utiliser même si l'abonnement est créé dans `ngOnInit`. Ne signaler que si le `ViewChild` est lu directement dans le constructeur ou `ngOnInit`, ou si une valeur est modifiée par programme (`setValue`, `patchValue`) avant `ngAfterViewInit`.
- Tests : le projet utilise Jasmine 3.8, pas Jest. Ne proposer que des matchers Jasmine (`toBe`, `toEqual`, `toHaveSize`, `toBeTruthy`, `toHaveBeenCalledWith`, `toHaveBeenCalledTimes`, `jasmine.objectContaining`…). `toHaveLength` et `toMatchObject` (Jest) n'existent pas ici.

## À vérifier en priorité

### Données et erreurs (🟠)
- Accès non protégés aux résultats GraphQL/HTTP : `result.data.x`, `.find(...).prop`, `[0].prop` sur un tableau possiblement vide.
- Apollo : sur une erreur RÉSEAU (serveur arrêté, HTTP 500, coupure), le callback `error` reçoit `graphQLErrors` VIDE : `error.graphQLErrors[0].message` (ou `[ZERO]`) y lève une TypeError et l'utilisateur ne voit rien. Correction : `error.graphQLErrors?.[0]?.message ?? 'message par défaut'`.
- `subscribe()` sans callback `error` sur un appel réseau dont l'échec doit être montré à l'utilisateur.
- `catchError` qui avale l'erreur sans rien afficher ni journaliser.
- Mutations : côté back, un échec arrive en général dans `errors[]` (callback `error`). Quand la réponse expose `ok`, `error` ou `erreur` (massification, occurrences d'étape et d'application, utilog, webservice), ce champ doit être vérifié AVANT d'afficher un succès ou de modifier l'état local (grille, store, formulaire). Afficher un succès puis une erreur, ou retirer des lignes alors que la réponse signale un échec : 🟠.
- Formulaires réactifs : `form.value` ignore les champs désactivés ; si un champ désactivé doit être envoyé, il faut `getRawValue()`.

### RxJS (🟠)
- `subscribe` imbriqué dans un autre `subscribe` : utiliser `switchMap` / `concatMap` / `mergeMap`.
- Mauvais opérateur d'aplatissement : `switchMap` pour une recherche ou un filtre, `concatMap` pour des écritures qui doivent rester ordonnées, `exhaustMap` pour un bouton de validation (évite les doubles envois). Un `mergeMap` ou `switchMap` sur une écriture peut perdre ou désordonner des enregistrements.
- Observables longs non libérés : `interval`, `timer` répété, `fromEvent`, `Subject`/`BehaviorSubject` de service, `valueChanges` de formulaire, `watchQuery().valueChanges`. Attendu : `takeUntilDestroyed()`, `takeUntil(destroy$)`, le pipe `async`, ou un abonnement rangé dans une propriété d'une classe `@AutoUnsubscribe`. Dans une classe `@AutoUnsubscribe`, un `.subscribe()` long dont le résultat n'est PAS rangé dans une propriété n'est pas libéré : 🟠.
- Classe `@AutoUnsubscribe` avec un `Subject` reçu en `@Input` (qui appartient au parent) : le décorateur appelle aussi `unsubscribe()` sur les Subjects et ferme donc celui du parent à la destruction de l'enfant ; le parent lève `ObjectUnsubscribedError` au `next()` suivant (🟠).
- `shareReplay` sans `{ bufferSize: 1, refCount: true }` sur un flux long.
- `RetryLink` Apollo qui rejoue aussi les mutations (double écriture possible) : 🟠.

### Cycle de vie et détection de changements
- `@Input()` lu dans le constructeur (encore `undefined`) au lieu de `ngOnInit` / `ngOnChanges` : 🟠.
- Composant `OnPush` qui modifie un tableau ou un objet en place (`push`, `splice`, mutation de propriété) : l'affichage ne se met pas à jour. Créer une nouvelle référence : 🟠.
- `setTimeout` utilisé pour contourner `ExpressionChangedAfterItHasBeenCheckedError` : 🟡, signaler le vrai problème de cycle.
- `addEventListener`, `setInterval`, `window.on…` sans nettoyage dans `ngOnDestroy` : 🟠.

### AG Grid
- Utilisation de `gridApi` avant `onGridReady` (encore `undefined`) : 🟠.
- `api.getRenderedNodes()` ne renvoie que les lignes AFFICHÉES (zone visible + tampon, après filtre). S'en servir pour reconstruire `rowData` fait disparaître les autres lignes ; s'en servir pour compter donne un total faux : 🟠. Utiliser `applyTransaction({ remove: [...] })` ou `api.forEachNode(...)`.
- Écouteurs ajoutés sur `params.eGridCell` ou `params.eGui` dans un cell renderer / editor sans retrait dans `destroy()` / `ngOnDestroy` : 🟠.
- Mise à jour de lignes par mutation directe de `rowData` sans `applyTransaction` / `setGridOption('rowData', …)` ni `getRowId` : l'affichage peut être faux (🟠).

### Sécurité
- HTML posé par le code, que l'assainissement d'Angular ne couvre pas : `element.innerHTML = …`, `insertAdjacentHTML`, cell renderer ou `valueFormatter` AG Grid qui renvoie une chaîne HTML (`` `<a>${params.value}</a>` ``, `'<div>' + valeur + '</div>'`). Avec une valeur saisie par un utilisateur (libellé, message, commentaire, contenu d'aide) : 🔴. Avec un code technique : 🟡. Correction : `textContent`, `document.createElement`, ou `DOMPurify.sanitize(...)` (déjà une dépendance du projet).
- `bypassSecurityTrust*` sur une donnée qui n'est pas passée par `DOMPurify.sanitize` : 🔴.
- `[innerHTML]` alimenté par une donnée serveur ou utilisateur : 🟡 (pas d'exécution de script, mais HTML non maîtrisé : liens, mise en forme). Préférer `{{ }}` si le contenu n'est pas censé être du HTML.
- Le back lit l'identité et le périmètre (`user.login`, `profile`, `user.organismes`) dans les en-têtes posés par `api-interceptor.ts` depuis `sessionStorage`, sans les vérifier. Nouvel en-tête d'identité, de profil ou de périmètre, ou nouvelle donnée de droits lue dans `sessionStorage`/`localStorage` : 🟠.
- Nouvelle route sans `canActivate`/`canLoad`/`canMatch` alors que les routes voisines en ont, ou module de feature chargé en lazy ET importé dans un autre module (ses routes deviennent accessibles à la racine, sans guard) : 🟠.
- Secret, token, mot de passe ou URL interne en dur dans le code ou dans `src/assets/configuration/*.json` : 🔴.
- Token ou donnée personnelle (NIR, SIRET, adresse…) écrits dans `console.log` ou stockés dans `localStorage` : 🟠.
- Guard ou masquage d'un bouton présenté comme seul contrôle d'accès : rappeler (🟡) que le contrôle doit aussi exister côté API.

### Performance (🟡, sauf impact évident)
- Appel de fonction ou getter coûteux dans un template (réévalué à chaque cycle) : préférer une propriété calculée ou un pipe pur.
- `*ngFor` sur une liste dynamique sans `trackBy` (`@for` impose `track`).
- Requête GraphQL déclenchée dans une boucle (N+1 côté front) : 🟠.

### Dates
- `new Date('YYYY-MM-DD')` (interprété en UTC, décalage d'un jour possible en France) ou comparaison de dates sous forme de chaînes : 🟠.

## Tests (.spec.ts)
- Sévérité maximale pour un problème dans un test : 🟡.
- Signaler uniquement ce qui est clairement faux : test sans aucun `expect`, assertion qui ne peut pas échouer, `fakeAsync` sans `tick()` / `flush()` alors que du code asynchrone doit s'exécuter, mock incohérent (ex. `ok: true` et `error` renseigné).
- Nouveau `xdescribe` / `xit` (test désactivé) ou `fdescribe` / `fit` (tous les autres tests ignorés) : 🟡.
- Pas de remarques de style, de couverture ou de « bonnes pratiques » sur les tests, ni de conseils de robustesse (sélecteurs CSS, accès `[0]` à un élément du DOM de test, etc.).

## Conventions du projet
- Notifications : `this.noteService.show({ title, classname, category })` avec `classname` parmi `'note-confirmation'`, `'note-erreur'`, `'note-avertissement'`, `'note-information'` et `category` de `ToastCategoryEnum` (`SUCCESS`, `ERROR`, `WARNING`, `INFO`). Les deux doivent correspondre (succès ↔ `note-confirmation`).
- Erreurs dans les grilles : `TableAsynchronousError` et `StringUtil.setError(uniqueRowKey, error, errors)` (`shared/utils/StringUtil.ts`). Une nouvelle copie locale de `setError` : 🟡, utiliser celle de `StringUtil`.
- Message d'erreur GraphQL : pas encore de helper partagé ; la forme attendue est `error.graphQLErrors?.[0]?.message ?? '…'`.
- Injection : `inject()` et l'injection par constructeur coexistent ; ne pas commenter ce choix.
