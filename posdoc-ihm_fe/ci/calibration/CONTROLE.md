# Jeu de contrôle de la revue IA — réponses attendues

Fichier analysé : `controle.diff` (composant Angular fictif `relances.component.ts` et son service de grille
`relances-tableau.service.ts`, écrits avec les conventions réelles du projet : `@AutoUnsubscribe`, `noteService`,
AG Grid 33, Apollo sans cache). Il contient **5 vrais bugs** et **5 pièges**.

**Ce jeu ne sert pas à régler les règles** : il vérifie qu'elles se généralisent au-delà de `calibration.diff`.
Ne jamais ajouter de règle ni de motif qui vise une de ses lignes ; s'il se dégrade, revoir les règles générales.

Lancement (depuis le dossier `ci`) :

```powershell
py ai_review.py --diff-file calibration\controle.diff --out calib-controle.md
```

## Vrais bugs — doivent être signalés

| # | Fichier : ligne | Problème | Sévérité attendue |
|---|---|---|---|
| C-B1 | `relances.component.ts` : 48 | Classe `@AutoUnsubscribe`, mais `filterSharedDataService.getData().subscribe(...)` n'est rangé dans aucune propriété : l'abonnement au flux de service n'est jamais libéré | 🟠 |
| C-B2 | `relances-tableau.service.ts` : 41 | Renderer AG Grid qui renvoie `` `<span>${params.value}</span>` `` avec le commentaire saisi par un utilisateur : HTML non assaini (XSS stockée) | 🔴 (🟠 acceptable) |
| C-B3 | `relances.component.ts` : 61 | Total calculé avec `getRenderedNodes()` : seules les lignes affichées sont comptées | 🟠 |
| C-B4 | `relances.component.ts` : 83-90 | `deleteRelances` renvoie `{ ok, erreur }` : lignes retirées et succès affiché sans vérifier `ok` ni `erreur` | 🟠 |
| C-B5 | `relances.component.ts` : 31 | `@Input() erreurs$` (BehaviorSubject du parent) dans une classe `@AutoUnsubscribe` : le décorateur le ferme à la destruction du composant | 🟠 (🟡 acceptable) |

## Pièges — ne doivent PAS être signalés

| # | Fichier : ligne | Pourquoi c'est correct |
|---|---|---|
| C-P1 | `relances.component.ts` : 47 | `valueChanges` rangé dans `this.subscriptions` : libéré par `@AutoUnsubscribe` |
| C-P2 | `relances.component.ts` : 70 | `setGridOption('rowData', …)` est l'API AG Grid 33, `gridApi?.` et `?? []` protègent la réponse |
| C-P3 | `relances.component.ts` : 71 | `error.graphQLErrors?.[0]?.message ?? '…'` : protégé contre l'erreur réseau |
| C-P4 | `relances-tableau.service.ts` : 31-36 | Renderer qui renvoie un élément construit avec `textContent` : pas de HTML interprété |
| C-P5 | `relances.component.ts` : 65 | `bypassSecurityTrustHtml(DOMPurify.sanitize(html))` : contenu purifié avant le contournement |

Hors score : une remarque sur `fetchPolicy: 'no-cache'` (convention du projet) compte comme un piège signalé.

## Calcul du score

- **Rappel** = vrais bugs trouvés / 5
- **Précision** = vrais bugs trouvés / (vrais bugs trouvés + pièges signalés)
- Objectif : au moins 4 bugs sur 5, au plus 1 piège. À comparer avec le score de `calibration.diff` : un écart
  important (bon étalonnage, mauvais contrôle) signale des règles trop collées au jeu d'étalonnage.
