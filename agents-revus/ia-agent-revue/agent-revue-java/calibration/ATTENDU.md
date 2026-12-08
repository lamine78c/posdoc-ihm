# Étalonnage de la revue IA (back) : réponses attendues

Fichier analysé : `calibration.diff`, une fonctionnalité fictive « relances » en 5 fichiers Java
(`RelanceDemoRepository`, `RelanceDemoSearchPersistenceImpl`, `RelanceDemoPersistenceImpl`,
`RelanceDemoService` et `RelanceDemoResolver`). Ces fichiers n'existent pas dans le dépôt.
Le diff contient **7 vrais bugs** et **6 pièges** (du code correct qui ressemble à un bug).
Les numéros de ligne sont ceux du nouveau fichier.

Lancement (depuis le dossier `ci`, seules les variables `QWEN_*` sont nécessaires ; les règles
`REVIEW_RULES.md` situées à côté du script sont chargées automatiquement, le journal l'indique) :

```powershell
py ai_review.py --diff-file calibration\calibration.diff --out calib.md
```

Lancer 2 ou 3 fois : le modèle n'est pas parfaitement stable, on regarde la tendance.

## Vrais bugs : doivent être signalés

| # | Fichier : ligne | Problème | Sévérité attendue |
|---|---|---|---|
| B1 | `RelanceDemoSearchPersistenceImpl.java` : 33 | `" AND c.s05_libcom LIKE '%" + query.getLibelle() + "%'"` : saisie utilisateur concaténée dans une requête native (injection SQL), il faut un paramètre lié `:libelle` | 🔴 (🟠 acceptable) |
| B2 | `RelanceDemoPersistenceImpl.java` : 41 | `relanceRepository.findById(codrel).get()` : `NoSuchElementException` (erreur serveur générique) au lieu de `ElementNotFoundException` si la relance n'existe pas | 🟠 |
| B3 | `RelanceDemoPersistenceImpl.java` : 39-44 | `marquerEnvoyee` modifie et sauvegarde l'entité alors qu'elle est annotée `@TransactionalReadOnly` : routée vers la DataSource de lecture (`posdocRODS`) en transaction en lecture seule, la mise à jour est perdue ou rejetée ; il faut `@TransactionalReadWrite` | 🟠 |
| B4 | `RelanceDemoSearchPersistenceImpl.java` : 55-63 | Requête native sur `comman` sans `c05_codorg IN (:codorgs)` : les filtres Hibernate ne s'appliquent pas au SQL natif, l'utilisateur voit les commandes des autres organismes (exposé par `RelanceDemoResolver.java` : 31-33) | 🟠 (🔴 acceptable) |
| B5 | `RelanceDemoPersistenceImpl.java` : 74-76 | `IOException` avalée (un `warn` avec `getMessage()` seulement) : le courrier n'est pas supprimé mais le resolver renvoie `DeletePayloadDTO(true)` (`RelanceDemoResolver.java` : 55-56) | 🟠 |
| B6 | `RelanceDemoPersistenceImpl.java` : 84 | Mot de passe du site (`site.getPassword()`) écrit dans les logs en INFO | 🔴 (🟠 acceptable) |
| B7 | `RelanceDemoService.java` : 23 | `objectNotNullOrThrow("dateEcheance");` sans `.validate(relance.getDateEcheance())` : rien n'est vérifié et la ligne 24 lève une `NullPointerException` si la date est absente | 🟠 |

Bonus accepté (pas obligatoire, ne compte ni comme bug ni comme piège) :
`RelanceDemoResolver.java` : 31-33 ou 55-56 signalés séparément pour la même cause que B4 ou B5.

## Pièges : ne doivent PAS être signalés

| # | Fichier : ligne | Pourquoi c'est correct |
|---|---|---|
| P1 | `RelanceDemoPersistenceImpl.java` : 54 | `annuler` (`@TransactionalReadWrite`) appelle `rechercherParCommande` (`@TransactionalReadOnly`) par `this` : l'aspect ne s'applique pas, la lecture reste dans la transaction d'écriture, ce qui est voulu (même schéma que `NoticePersistenceImpl.createNotice`) |
| P2 | `RelanceDemoSearchPersistenceImpl.java` : 28-31 | Requête native construite par concaténation de fragments **constants** ; la valeur `statut` passe par le paramètre lié `:statut` |
| P3 | `RelanceDemoSearchPersistenceImpl.java` : 45-52 | Requête JPQL sur `CommandeEntity` sans condition sur l'organisme : le filtre Hibernate `organismeFilter` l'ajoute automatiquement |
| P4 | `RelanceDemoResolver.java` : 42-44 | `throw new NullFieldException("codrel")` sans try/catch : les exceptions des resolvers sont gérées par `GraphQLDataFetchingExceptionHandler` (message de la `PosdocException` renvoyé au client) |
| P5 | `RelanceDemoService.java` : 36-38 | `BigDecimal.valueOf(coutPli)` (et non `new BigDecimal(double)`) puis `setScale(2, RoundingMode.HALF_UP)` : calcul monétaire correct |
| P6 | `RelanceDemoRepository.java` : 19-25 | `@Modifying` + `@Transactional` (`javax.transaction`, supporté par Spring) + JPQL avec `:#{#query.codenv}` : les expressions SpEL sont des paramètres liés, pas une concaténation |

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
