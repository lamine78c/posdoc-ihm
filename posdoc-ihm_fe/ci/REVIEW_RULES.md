# Règles de revue — front POSDOC (posdoc-ihm-fe)

## Contexte technique
- Angular (version : À COMPLÉTER), Angular Material, AG Grid, Apollo Angular (GraphQL), RxJS, tests Jasmine/Karma, E2E Playwright.
- Le build, ESLint et Sonar tournent déjà : ne pas commenter ce qu'ils détectent (compilation, typage, `any`, style, nommage, imports inutilisés).

## Faits à respecter (ne PAS signaler comme erreur)
- Apollo : `apollo.mutate()` renvoie `Observable<MutationResult<T>>` ; `apollo.query()` et `watchQuery().valueChanges` renvoient `ApolloQueryResult<T>`. Utiliser `MutationResult` pour une mutation est correct.
- Observables qui se terminent seuls (pas de fuite si non désabonnés, au plus 🟡) : `apollo.mutate()`, `apollo.query()`, `HttpClient`, `MatDialogRef.afterClosed()`, `ActivatedRoute.params/queryParams/data` (nettoyés par le routeur), le pipe `async`.
- Jasmine : `spyOn(obj, 'm')` sans `.and...` remplace la méthode et renvoie `undefined` (n'appelle PAS la vraie). Ce n'est pas un problème en soi.
- JavaScript : `?.` court-circuite toute la chaîne (`a?.b()[0].c` vaut `undefined` sans erreur si `a` est null). Ne signaler que les accès SANS `?.`.
- JavaScript : `new Set(undefined)` et `new Set(null)` créent un ensemble VIDE sans erreur ; `[...new Set(undefined)]` vaut `[]`. Seuls le spread direct d'une valeur absente (`[...undefined]`) ou `for…of` sur `undefined` plantent.
- Templates Angular : `{{ }}` et `[property]` échappent automatiquement le HTML. Pas de risque XSS sans `[innerHTML]` ni `bypassSecurityTrust*`.
- Une faute de frappe dans un nom utilisé de façon cohérente : 🟡 au plus.
- `@ViewChild` (static: false) est résolu avant `ngAfterViewInit`, donc AVANT toute interaction utilisateur. Un callback déclenché par l'utilisateur (`valueChanges`, `(click)`, événement) peut l'utiliser même si l'abonnement est créé dans `ngOnInit`. Ne signaler que si le `ViewChild` est lu directement dans le constructeur ou `ngOnInit`, ou si une valeur est modifiée par programme (`setValue`, `patchValue`) avant `ngAfterViewInit`.
- Tests : le projet utilise Jasmine, pas Jest. Ne proposer que des matchers Jasmine (`toBe`, `toEqual`, `toHaveSize`, `toBeTruthy`, `toHaveBeenCalledWith`, `toHaveBeenCalledTimes`…). Les matchers propres à Jest n'existent pas ici : `toHaveLength` (utiliser `toHaveSize`), `toMatchObject` (utiliser `jasmine.objectContaining`).

## À vérifier en priorité

### Données et erreurs (🟠)
- Accès non protégés aux résultats GraphQL/HTTP : `result.data.x`, `error.graphQLErrors[0].message`, `.find(...).prop`, `[0].prop` sur un tableau possiblement vide.
- `subscribe()` sans gestion d'erreur sur un appel réseau dont l'échec doit être montré à l'utilisateur.
- `catchError` qui avale l'erreur sans rien afficher ni journaliser.
- Réponses de mutation GraphQL de la forme `{ ok, error }` : le champ `error` (ou `ok === false`) doit être vérifié AVANT d'afficher un message de succès ou de modifier l'état local (grille AG Grid, store, formulaire). Afficher un succès puis une erreur, ou retirer des lignes alors que la réponse contient une erreur : 🟠.
- Formulaires réactifs : `form.value` ignore les champs désactivés ; si un champ désactivé doit être envoyé, il faut `getRawValue()`.

### RxJS (🟠)
- `subscribe` imbriqué dans un autre `subscribe` : utiliser `switchMap` / `concatMap` / `mergeMap`.
- Mauvais opérateur d'aplatissement : `switchMap` pour une recherche ou un filtre, `concatMap` pour des écritures qui doivent rester ordonnées, `exhaustMap` pour un bouton de validation (évite les doubles envois). Un `mergeMap` ou `switchMap` sur une écriture peut perdre ou désordonner des enregistrements.
- Observables longs non libérés : `interval`, `timer` répété, `fromEvent`, `Subject`/`BehaviorSubject` de service, `valueChanges` de formulaire, `watchQuery().valueChanges`. Attendu : `takeUntilDestroyed()`, `takeUntil(destroy$)` avec `destroy$` complété dans `ngOnDestroy`, ou le pipe `async`.
- `shareReplay` sans `{ bufferSize: 1, refCount: true }` sur un flux long.

### Cycle de vie et détection de changements
- `@Input()` lu dans le constructeur (encore `undefined`) au lieu de `ngOnInit` / `ngOnChanges` : 🟠.
- Composant `OnPush` qui modifie un tableau ou un objet en place (`push`, `splice`, mutation de propriété) : l'affichage ne se met pas à jour. Créer une nouvelle référence : 🟠.
- `setTimeout` utilisé pour contourner `ExpressionChangedAfterItHasBeenCheckedError` : 🟡, signaler le vrai problème de cycle.
- `addEventListener`, `setInterval`, `window.on…` sans nettoyage dans `ngOnDestroy` : 🟠.

### AG Grid
- Utilisation de `gridApi` / `columnApi` avant `onGridReady` (encore `undefined`) : 🟠.
- Écouteurs ajoutés sur `params.eGridCell` ou `params.eGui` dans un cell renderer / editor sans retrait dans `destroy()` / `ngOnDestroy` : 🟠.
- Mise à jour de lignes par mutation directe de `rowData` sans `applyTransaction` / `setGridOption('rowData', …)` ni `getRowId` : l'affichage peut être faux (🟠).

### Sécurité
- `[innerHTML]` alimenté par une donnée serveur ou utilisateur sans assainissement, ou `bypassSecurityTrust*` : 🔴.
- Secret, token, mot de passe ou URL interne en dur dans le code : 🔴.
- Token ou donnée personnelle (NIR, SIRET, adresse…) écrits dans `console.log` ou stockés dans `localStorage` : 🟠.
- Guard ou masquage d'un bouton présenté comme seul contrôle d'accès : rappeler (🟡) que le contrôle doit aussi exister côté API.

### Performance (🟡, sauf impact évident)
- Appel de fonction ou getter coûteux dans un template (réévalué à chaque cycle) : préférer une propriété calculée ou un pipe pur.
- `*ngFor` / `@for` sur une liste dynamique sans `trackBy` / `track`.
- Requête GraphQL déclenchée dans une boucle (N+1 côté front) : 🟠.

### Dates
- `new Date('YYYY-MM-DD')` (interprété en UTC, décalage d'un jour possible en France) ou comparaison de dates sous forme de chaînes : 🟠.

## Tests (.spec.ts)
- Sévérité maximale pour un problème dans un test : 🟡.
- Signaler uniquement ce qui est clairement faux : test sans aucun `expect`, assertion qui ne peut pas échouer, `fakeAsync` sans `tick()` / `flush()` alors que du code asynchrone doit s'exécuter, mock incohérent (ex. `ok: true` et `error` renseigné).
- Pas de remarques de style, de couverture ou de « bonnes pratiques » sur les tests, ni de conseils de robustesse (sélecteurs CSS, accès `[0]` à un élément du DOM de test, etc.).

## Conventions du projet (À COMPLÉTER par l'équipe)
- Gestion des erreurs GraphQL : (ex. utiliser le helper partagé `getGraphQLErrorMessage(error)` s'il existe).
- Notifications : `noteService.show(...)` avec `ToastCategoryEnum`.
- Désabonnement : (préciser la convention retenue : `takeUntilDestroyed`, `subscriptions.add`, `destroy$`…).
