# Règles de revue : back POSDOC (posdoc-ihm-be)

## Contexte technique
- Java 11 (`java.version` du `pom.xml` racine) : pas de `record`, pas de `switch` en expression, pas de text blocks (`"""`), pas de `Stream.toList()` (Java 16). Les corrections proposées doivent compiler en Java 11.
- Spring Boot 2.7.18 (parent du `pom.xml` racine) : Spring 5.3, Hibernate 5.6, `javax.persistence` / `javax.validation` (PAS `jakarta.*`), JUnit 5, Mockito 4.
- GraphQL : `graphql-spring-boot-starter` 7.1.0 (GraphQL Java Kickstart, `posdoc-ihm-be-ws/pom.xml`) avec graphql-java forcé en 14.1 ; resolvers `@Component` qui étendent `AbstractResolver` ; schémas dans `ws/src/main/resources/graphql/*.graphqls`.
- MapStruct 1.5.5.Final (mappers `XxxMapper.INSTANCE`), Lombok 1.18.12, PostgreSQL en production, H2 (`MODE=LEGACY`) pour les tests.
- Modules Maven : `commons` (exceptions, utilitaires, contexte), `domain` (services métier `primary` et ports `secondary`), `database` (entités, repositories, `*PersistenceImpl`), `security`, `flyway`, `ws` (resolvers, configuration, jobs `@Scheduled`).
- Les migrations Flyway ne sont pas dans ce dépôt (copiées depuis `posdoc-env` au build).
- La compilation, les tests et Sonar tournent déjà : ne pas commenter ce qu'ils détectent (compilation, types, génériques, imports, annotations Lombok, style, nommage, code mort).

## Faits à respecter (ne PAS signaler comme erreur)
- Architecture hexagonale : les services de `domain/.../primary` sont des POJO sans annotation Spring, instanciés par `@Bean` dans `ws/configuration/DomainConfiguration.java`. L'absence de `@Service` ou de `@Transactional` y est normale.
- Les transactions sont portées par les `*PersistenceImpl` du module `database` avec `@TransactionalReadOnly` ou `@TransactionalReadWrite` (annotations du projet, méta-annotées `@Transactional`), et par les repositories.
- `@TransactionalReadOnly` et `@TransactionalReadWrite` sont lues par `DataSourceChoserAspect` qui route vers `posdocRODS` (lecture) ou `posdocRWDS` (écriture). Sans annotation, la DataSource d'écriture est utilisée par défaut : ce n'est pas un bug.
- Une méthode `@TransactionalReadWrite` qui appelle par `this` une méthode `@TransactionalReadOnly` de la même classe est voulue : la lecture reste dans la transaction d'écriture (ex. `NoticePersistenceImpl.java:132`).
- `javax.transaction.Transactional` sur un repository est supporté par Spring au même titre que `org.springframework.transaction.annotation.Transactional`.
- Dans une `@Query`, `:param` et les expressions SpEL `:#{#query.champ}` sont des paramètres liés : pas d'injection SQL.
- Concaténer une CONSTANTE (`'" + TYPETP_DIS + "'`, `static final`) dans une `@Query` ou une requête native est sans risque.
- Concaténer une valeur déjà typée (`LocalDate`, `LocalDateTime`, nombre) ou vérifiée par une liste blanche est sans risque (ex. `BonTravailSearchPresistenceImpl.java:320`, `delmspValidValues`).
- Cloisonnement par organisme : `SecurityInterceptor` active les filtres Hibernate `organismeFilter` et `organismeRessourceFilter` à partir de l'en-tête `user.organismes`. Les requêtes JPQL, Criteria et dérivées (`findByXxx`) sur une entité annotée `@Filter` sont filtrées automatiquement : ne pas réclamer de condition sur l'organisme.
- Entités `@Filter` : AdresseRetour (`ficadr`), Application (`applis`), Commande (`comman`), Destinataire (`destin`), Exemplaire (`exempl`), Fichier (`fichie`), GenDoc (`gendoc`), GenEtp (`genetp`), OrganiClient (`organi_client_snv2`), Organisme (`organi`), Ressource (`ressou`).
- Exceptions dans un resolver : pas besoin de try/catch. `GraphQLDataFetchingExceptionHandler` les traite ; `GraphqlErrorResponse` renvoie au client le message d'une `PosdocException` (et ses sous-classes `NullFieldException`, `ElementNotFoundException`, `AlreadyExistingElement`…) et « Une erreur serveur est survenue » pour toute autre exception.
- Lever une `PosdocException` (ou une sous-classe) pour une erreur fonctionnelle est la convention ; son message est destiné à l'utilisateur.
- `Optional` : `orElse`, `orElseGet`, `orElseThrow(() -> new Xxx(...))`, `ifPresent` et `map` ne lèvent pas d'exception sur une valeur absente.
- `BigDecimal.valueOf(double)` et `new BigDecimal(String)` sont corrects ; `setScale(n, RoundingMode.HALF_UP)` est l'arrondi attendu.
- Colonnes de tri et de filtre de la recherche générique (`GenericSearchSpecification`, `AbstractObjectPersistence.pageRequestOf`) : validées par JPA Criteria et Spring Data, pas d'injection.
- Jobs `@Scheduled` : un `catch (Exception e) { log.error("...", e); }` au niveau du job est voulu (le job ne doit pas s'arrêter), ex. `BonTravailPurgeService.java:70`.
- Les mappers MapStruct `Mappers.getMapper(...)` stockés dans un champ `static final` sont thread-safe.
- Une faute de frappe dans un nom utilisé de façon cohérente (ex. `BonTravailSearchPresistenceImpl`, `DataSourceChoserAspect`) : 🟡 au plus.
- Journalisation : SLF4J (`LoggerFactory.getLogger`) ou `@Slf4j` ; placeholders `{}`. Un `if (LOGGER.isDebugEnabled())` autour d'un `debug` n'est pas superflu.

## À vérifier en priorité

### Injection SQL et requêtes (🔴)
- Valeur venant de l'utilisateur ou de la base (DTO, query, paramètre de resolver, getter d'entité) concaténée dans du SQL natif, du JPQL ou une `@Query` : 🔴. Exiger un paramètre lié `:param` (ex. existant : `GenEtpPersistenceImpl.java:140`).
- `LIKE '%" + valeur + "%'` : même règle ; la correction est `LIKE :motif` avec `setParameter("motif", "%" + valeur + "%")`.

### Cloisonnement par organisme (🟠, 🔴 si exposé à l'utilisateur)
- Requête native (`createNativeQuery`, `@Query(nativeQuery = true)`) sur une table cloisonnée sans condition `codorg IN (:codorgs)` : les filtres Hibernate ne s'appliquent PAS au SQL natif.
- `findById`, `getById`, `existsById` ou `entityManager.find` sur une entité cloisonnée dont l'identifiant vient du client : les filtres Hibernate ne s'appliquent PAS au chargement par identifiant. Vérifier l'organisme ou passer par une requête filtrée.
- Requête exécutée hors du thread de la requête HTTP (`@Scheduled`, `@Async`, `CompletableFuture`, `parallelStream`) : ni filtre Hibernate ni `ContextHolder` ; si elle doit être cloisonnée, l'organisme doit être passé explicitement.

### Transactions et routage lecture/écriture (🟠)
- Écriture (`save`, `delete`, setter sur une entité chargée, `@Modifying`) dans une méthode `@TransactionalReadOnly` : routée vers la DataSource de lecture en transaction en lecture seule, la modification est perdue ou rejetée. Il faut `@TransactionalReadWrite`.
- `@TransactionalReadWrite` sur une méthode `private`, ou appelée uniquement par `this` depuis une méthode sans transaction de la même classe : sans effet (proxy Spring), les écritures s'exécutent sans transaction.
- Méthode `@Modifying` de repository sans `@Transactional` sur elle-même et appelée hors d'une transaction : `TransactionRequiredException`.
- `@QueryLog` sur une méthode de repository : chaque paramètre doit porter `@Param` en PREMIÈRE annotation et l'action doit être `DELETE` ou `UPDATE`, sinon `QueryAspect` lève une exception à l'exécution.
- Clé assignée (`@EmbeddedId` ou `@Id` sans `@GeneratedValue`) : `save()` fait un `merge`, donc écrase silencieusement une ligne existante. Une création doit d'abord vérifier `existsById` et lever `AlreadyExistingElement` (ex. `NoticePersistenceImpl.java:121`, `ServerService.java:61`).
- Chargement paresseux dans une boucle ou un `stream().map` (`getXxx()` d'une relation `@OneToMany` / `@ManyToOne` LAZY par élément) ou requête de repository dans une boucle : N+1, 🟠 si la liste n'est pas bornée.

### Validation dans le domaine (🟠)
- Validateur créé sans être appliqué : `objectNotNullOrThrow("champ");` seul ne vérifie rien, il faut `.validate(valeur)` (ex. existant : `TarifService.java:57`, puis NPE ligne 60).
- `Optional.get()` ou `orElseThrow()` sans argument sur un résultat de repository : `NoSuchElementException` renvoyée comme « erreur serveur ». Attendu : `orElseThrow(() -> new ElementNotFoundException(...))`.
- Valeur possiblement nulle (champ facultatif d'un DTO GraphQL, retour de repository, `Map.get`) déréférencée sans vérification : 🟠.

### Erreurs et exceptions (🟠)
- Exception avalée : `catch` vide, ou qui se contente de journaliser puis continue alors que l'appelant croit l'opération réussie (ex. renvoie `DeletePayloadDTO(true)`, `ok`) : 🟠 (ex. existant : `ActionInterceptor.java:173`).
- Seul `e.getMessage()` est journalisé dans un `catch` : la pile est perdue, passer `e` en dernier argument du logger (🟡, 🟠 si c'est le seul traitement de l'erreur).
- `catch (Exception e)` qui relance une exception sans la cause (`new PosdocException(msg)` au lieu de `new PosdocException(msg, e)`) : 🟡.
- `throw new RuntimeException(...)` ou exception technique dans un cas fonctionnel prévu : le client reçoit « Une erreur serveur est survenue » au lieu du message, il faut une `PosdocException` : 🟡.
- Ressource non fermée (`InputStream`, `OutputStream`, `PDDocument`, `PdfDocument`, `Files.newBufferedReader`…) hors `try-with-resources` : 🟠.

### Données sensibles (🔴)
- Mot de passe, token, clé, IBAN, NIR écrits dans un log, à n'importe quel niveau : 🔴.
- Objet journalisé (`LOGGER.debug("...{}", dto)`) dont le `toString()` Lombok contient un mot de passe : 🔴 (ex. existant : `SitesResolver.java:70` avec `CreateOrUpdateSiteCNPInputDTO`, `RessourceResolver.java:67`). Correction compatible Lombok 1.18.12 : `@ToString.Exclude` sur le champ.
- Secret placé dans le message ou les `getExtensions()` d'une `PosdocException` : renvoyé au client GraphQL (ex. existant : `InvalidCredentialsException.java:30`) : 🔴.
- Mot de passe, token ou URL interne en dur dans le code Java ou dans un `application*.yml` versionné : 🔴.
- Nouveau champ `password` / `passwd` exposé dans un type GraphQL de sortie (`.graphqls`) : 🔴.
- Chemin de fichier construit avec une valeur venant du client (`Paths.get(dir, nom)`, `new File(...)`) sans contrôle de `..` : 🟠.

### Historisation et conventions de mutation (🟡)
- Nouvelle mutation GraphQL (méthode `create*`, `update*`, `delete*` d'un resolver) sans `@Historisable(form = ..., action = ...)` : 🟡.
- Champ ajouté à un `.graphqls` (Query, Mutation ou type) sans méthode de resolver ni getter correspondant : erreur au démarrage de GraphQL Java Kickstart, 🟠.

### Calculs et dates (🟠)
- `new BigDecimal(double)` ou calcul monétaire en `double` / `float` : 🟠, utiliser `BigDecimal.valueOf` ou `new BigDecimal(String)`.
- Conversion qui tronque silencieusement (`intValue()`, cast `(int)`) sur un montant : 🟠 (ex. `CoutPliConverter.convertToDatabaseColumn`).
- `SimpleDateFormat` ou `DecimalFormat` partagé en `static` : non thread-safe, utiliser `DateTimeFormatter`.
- Comparaison de chaînes ou d'objets `Integer`/`Long` avec `==` : 🟠.

### SQL et compatibilité H2 (🟡)
- Fonction ou syntaxe propre à PostgreSQL (`ILIKE`, `::type`, `STRING_AGG`, `ON CONFLICT`, `DATE_TRUNC`) dans une requête native : vérifier qu'elle passe sur H2 `MODE=LEGACY` des tests, sinon les tests d'intégration échoueront : 🟡.

## Tests (`src/test/`, `*Test.java`, `*IT.java`)
- Sévérité maximale pour un problème dans un test : 🟡.
- Le projet utilise JUnit 5 (`org.junit.jupiter.api.Assertions` : `assertEquals`, `assertNotNull`, `assertTrue`, `assertThrows`…) et Mockito (`@Mock`, `@InjectMocks`, `MockitoExtension`, `mockito-inline` pour `MockedStatic`). AssertJ n'est pas utilisé : ne pas proposer `assertThat(...)`. Pas de JUnit 4 (`@RunWith`, `@Before`).
- Tests d'intégration : `@SpringBootTest` + `@Sql(...)` pour les données, `GraphQLTestTemplate.perform("graphql-requests/....graphql", variables)` via `AbstractGraphqlTest`.
- Signaler uniquement ce qui est clairement faux : test sans aucune assertion ni `verify`, assertion qui ne peut pas échouer, `assertThrows` dont l'exécutable n'appelle pas le code testé, `MockedStatic` non fermé (hors `try-with-resources`), mock incohérent.
- Pas de remarques de style, de couverture ou de « bonnes pratiques » sur les tests.

## Conventions du projet
- Erreurs fonctionnelles : `PosdocException` et ses sous-classes du module `commons` (`fr.acoss.posdoc.exceptions`).
- Validation : `Validator<T>` et `CommonValidators` du domaine (`.validate(...)`, `.orThrow(...)`).
- Persistance : un port `domain/.../secondary/XxxPersistence` implémenté par `database/services/XxxPersistenceImpl` ; repositories `extends GenericRepository<Entity, Id>`.
- Mappers : MapStruct, `XxxMapper.INSTANCE`.
- Booléens en base : `BooleanConverter` (0/1).
- Jobs : `@Scheduled(zone = "Europe/Paris")` + `AbstractLockedJobRunner` (verrou en base).
