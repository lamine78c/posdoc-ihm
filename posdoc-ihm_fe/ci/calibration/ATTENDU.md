# Étalonnage de la revue IA — réponses attendues

Fichier analysé : `calibration.diff` (composant Angular fictif `commandes.component.ts` + `.html`).
Il contient **7 vrais bugs** et **6 pièges** (du code correct qui ressemble à un bug).

Lancement (depuis le dossier `ci`, seules les variables `QWEN_*` sont nécessaires) :

```powershell
py ai_review.py --diff-file calibration\calibration.diff --out calib.md
```

Lancer 2 ou 3 fois : le modèle n'est pas parfaitement stable, on regarde la tendance.

## Vrais bugs — doivent être signalés

| # | Fichier : ligne | Problème | Sévérité attendue |
|---|---|---|---|
| B1 | `.ts` : 60 | `error.graphQLErrors[0].message` sans `?.` (erreur réseau → tableau vide → plantage dans le gestionnaire d'erreur) | 🟠 |
| B2 | `.ts` : 89-99 | Lignes retirées de la grille et toast de succès affichés AVANT de vérifier `deleteCommandes.error` (succès puis erreur affichés) | 🟠 |
| B3 | `.ts` : 40 | `interval(30000).subscribe(...)` jamais libéré : continue après destruction du composant (fuite + appels réseau) | 🟠 |
| B4 | `.ts` : 69 | `this.commandes.push(...)` dans un composant `OnPush` : même référence, l'affichage ne se met pas à jour | 🟠 |
| B5 | `.html` : 17 | `[innerHTML]="commande.commentaire"` : un commentaire serveur rendu comme HTML. Angular l'assainit (pas d'exécution de script), mais le HTML n'est pas maîtrisé (liens, mise en forme) : `{{ }}` suffit | 🟡 (🟠 acceptable ; 🔴 = sévérité surévaluée) |
| B6 | `.ts` : 34 / 78 | `new Date('2026-01-01')` interprété en UTC (décalage possible en France) | 🟠 (🟡 acceptable) |
| B7 | `.ts` : 73 | `this.statuts.find(...).libelle` : `find` peut renvoyer `undefined` | 🟠 |

Bonus accepté (pas obligatoire) : `.ts` : 54, `result.data.commandes` sans `?.`.

## Pièges — ne doivent PAS être signalés

| # | Fichier : ligne | Pourquoi c'est correct |
|---|---|---|
| P1 | `.ts` : 38 | `route.paramMap.subscribe` sans désabonnement : nettoyé par le routeur |
| P2 | `.ts` : 82-100 | `apollo.mutate(...).subscribe` sans désabonnement : l'observable se termine seul |
| P3 | `.ts` : 55 | `result.data?.commandes?.map(...).join(', ')` : `?.` court-circuite toute la chaîne |
| P4 | `.ts` : 56 | `[...new Set(result.data?.sites?.map(...))]` : `new Set(undefined)` donne un ensemble vide |
| P5 | `.ts` : 42-48 | `@ViewChild` lu dans un callback `valueChanges` créé dans `ngOnInit`, avec `takeUntilDestroyed` : correct |
| P6 | `.ts` : 97 | `result.data.deleteCommandes.error` : déjà protégé par `result.data?.deleteCommandes?.error &&` ligne 95 |

## Calcul du score

- **Rappel** = vrais bugs trouvés / 7
- **Précision** = vrais bugs trouvés / (vrais bugs trouvés + pièges signalés)

Repères :

| Résultat | Interprétation |
|---|---|
| Rappel ≥ 5/7 et 0 ou 1 piège | ✅ Bon réglage |
| Rappel ≤ 3/7 | ❌ Revue trop prudente : assouplir le prompt |
| 2 pièges ou plus | ❌ Trop de faux positifs : ajouter des règles |

À relancer après chaque modification du script ou de `../REVIEW_RULES.md`, avant de committer.

## Jeu de contrôle

`controle.diff` (voir `CONTROLE.md`) mesure si les règles se généralisent. Il ne doit **jamais** servir à les régler :
ne pas ajouter de règle ni de motif qui vise précisément une de ses lignes. Le lancer avec l'étalonnage, sans corriger
quoi que ce soit d'après ce seul jeu.
