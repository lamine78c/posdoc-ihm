package fr.acoss.posdoc.database.interceptor;

import fr.acoss.posdoc.context.Context;
import fr.acoss.posdoc.context.ContextHolder;
import fr.acoss.posdoc.database.dao.HistoryRepository;
import fr.acoss.posdoc.database.entities.CommandeCompositeId;
import fr.acoss.posdoc.database.entities.CommandeEntity;
import fr.acoss.posdoc.database.entities.HistoryEntity;
import fr.acoss.posdoc.database.entities.UtiLogEntity;
import fr.acoss.posdoc.database.services.VersionAdelaideService;
import fr.acoss.posdoc.types.MyslogAction;
import org.hibernate.type.Type;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.persistence.Column;
import javax.persistence.Id;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests unitaires de {@link ActionInterceptor} (interceptor Hibernate d'historisation dans la table myslog).
 * <p>
 * Contrairement à {@code TestActionInterceptor} (test d'intégration Spring/H2), ces tests appellent directement
 * les callbacks Hibernate (onSave / onFlushDirty / onDelete) avec des repository mockés.
 */
@ExtendWith(MockitoExtension.class)
class ActionInterceptorTest {

    private static final Type[] NO_TYPES = new Type[0];
    private static final String VERSION = "6.0.1";

    @Mock
    private HistoryRepository historyRepository;

    @Mock
    private VersionAdelaideService versionAdelaideService;

    private ActionInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new ActionInterceptor();
        interceptor.setHistoryRepository(historyRepository);
        interceptor.setVersionAdelaideService(versionAdelaideService);

        ContextHolder.setContext(Context.builder()
                .host("poste-01")
                .user("jdoe")
                .id(42)
                .build());
    }

    @AfterEach
    void tearDown() {
        ContextHolder.unload();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Entités de test (classes "entité" minimalistes : seules les annotations JPA sont lues par réflexion)
    // ------------------------------------------------------------------------------------------------------------

    /** Entité à identifiant simple, avec un champ sans @Column (ne doit pas être historisé). */
    static class SimpleIdEntity {
        @Id
        @Column(name = "c99_ident")
        private Integer ident;

        @Column(name = "s99_libell")
        private String libelle;

        @Column(name = "s99_commen")
        private String commentaire;

        /** Pas de @Column : champ technique, ignoré par l'interceptor. */
        private String nonPersiste;

        SimpleIdEntity(Integer ident, String libelle, String commentaire, String nonPersiste) {
            this.ident = ident;
            this.libelle = libelle;
            this.commentaire = commentaire;
            this.nonPersiste = nonPersiste;
        }
    }

    /** Nom court (pas de suffixe "Entity", moins de 6 caractères) : le libellé d'entité est conservé tel quel. */
    static class Lot {
        @Id
        @Column(name = "c98_codlot")
        private String code;

        Lot(String code) {
            this.code = code;
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------------------------

    private static CommandeEntity commande(String libelle) {
        return new CommandeEntity(new CommandeCompositeId("A", "org", "app", "code"), libelle);
    }

    private HistoryEntity captureSavedHistory() {
        ArgumentCaptor<HistoryEntity> captor = ArgumentCaptor.forClass(HistoryEntity.class);
        verify(historyRepository).save(captor.capture());
        return captor.getValue();
    }

    private static final String COMMANDE_KEY_COLUMNS = "c05_codenv=A,c05_codorg=org,c05_codapp=app,c05_codcom=code";

    // ------------------------------------------------------------------------------------------------------------
    // Entités ignorées
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class EntitesIgnorees {

        @Test
        void onSave_historyEntity_nEstPasHistorisee() {
            boolean modified = interceptor.onSave(new HistoryEntity(), 1, new Object[0], new String[0], NO_TYPES);

            assertFalse(modified);
            verifyNoInteractions(historyRepository, versionAdelaideService);
        }

        @Test
        void onSave_utiLogEntity_nEstPasHistorisee() {
            boolean modified = interceptor.onSave(new UtiLogEntity(), 1, new Object[0], new String[0], NO_TYPES);

            assertFalse(modified);
            verifyNoInteractions(historyRepository, versionAdelaideService);
        }

        @Test
        void onFlushDirty_historyEntity_nEstPasHistorisee() {
            boolean modified = interceptor.onFlushDirty(new HistoryEntity(), 1,
                    new Object[0], new Object[0], new String[0], NO_TYPES);

            assertFalse(modified);
            verifyNoInteractions(historyRepository, versionAdelaideService);
        }

        @Test
        void onFlushDirty_utiLogEntity_nEstPasHistorisee() {
            boolean modified = interceptor.onFlushDirty(new UtiLogEntity(), 1,
                    new Object[0], new Object[0], new String[0], NO_TYPES);

            assertFalse(modified);
            verifyNoInteractions(historyRepository, versionAdelaideService);
        }

        @Test
        void onDelete_historyEntity_nEstPasHistorisee() {
            interceptor.onDelete(new HistoryEntity(), 1, new Object[0], new String[0], NO_TYPES);

            verifyNoInteractions(historyRepository, versionAdelaideService);
        }

        @Test
        void onDelete_utiLogEntity_nEstPasHistorisee() {
            interceptor.onDelete(new UtiLogEntity(), 1, new Object[0], new String[0], NO_TYPES);

            verifyNoInteractions(historyRepository, versionAdelaideService);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Données communes (contexte, version, libellé d'entité, date)
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class DonneesCommunes {

        @Test
        void historique_reprendLeContexteUtilisateurEtLaVersionAdelaide() {
            when(versionAdelaideService.getAdelaideVersion()).thenReturn(VERSION);
            LocalDateTime before = LocalDateTime.now();

            interceptor.onSave(commande("libelle"), null, null, null, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            LocalDateTime after = LocalDateTime.now();
            assertAll(
                    () -> assertEquals("poste-01", history.getStation()),
                    () -> assertEquals("jdoe", history.getUtilisateur()),
                    () -> assertEquals(42, history.getCodulo()),
                    () -> assertEquals(VERSION, history.getVersio()),
                    () -> assertNull(history.getId(), "l'id est généré par la séquence en base"),
                    () -> assertNotNull(history.getInsertionDate()),
                    () -> assertFalse(history.getInsertionDate().isBefore(before)),
                    () -> assertFalse(history.getInsertionDate().isAfter(after))
            );
        }

        @Test
        void historique_sansContexteExplicite_utiliseLesValeursParDefautDuContexte() {
            ContextHolder.unload();

            interceptor.onSave(commande("libelle"), null, null, null, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertAll(
                    () -> assertEquals(" ", history.getStation()),
                    () -> assertEquals("UNKNOWN", history.getUtilisateur()),
                    () -> assertNull(history.getCodulo()),
                    () -> assertNull(history.getVersio(), "version Adelaide non chargée en cache")
            );
        }

        @Test
        void libelleEntite_supprimeLeSuffixeEntityEtTronqueA6Caracteres() {
            interceptor.onSave(commande("libelle"), null, null, null, NO_TYPES);

            assertEquals("Comman", captureSavedHistory().getEntite());
        }

        @Test
        void libelleEntite_nomCourtSansSuffixe_estConserveTelQuel() {
            interceptor.onSave(new Lot("L01"), "L01", null, null, NO_TYPES);

            assertEquals("Lot", captureSavedHistory().getEntite());
        }

        @Test
        void libelleEntite_classeImbriquee_utiliseLeNomSimple() {
            interceptor.onSave(new SimpleIdEntity(1, "a", "b", "c"), 1, null, null, NO_TYPES);

            // "SimpleIdEntity" -> "SimpleId" -> "Simple"
            assertEquals("Simple", captureSavedHistory().getEntite());
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // INSERT
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class OnSave {

        @Test
        void onSave_idComposite_historiseToutesLesColonnesDansSortie() {
            boolean modified = interceptor.onSave(commande("libelle"), null, null, null, NO_TYPES);

            assertFalse(modified, "l'interceptor ne modifie jamais l'état de l'entité");
            HistoryEntity history = captureSavedHistory();
            assertEquals(MyslogAction.INSERT, history.getActionUtilisateur());
            assertNull(history.getEntree());
            assertNull(history.getCondition());
            // Les colonnes de l'@EmbeddedId sont aplaties et triées (codenv, codorg, codapp, codcom),
            // les autres colonnes viennent ensuite.
            assertEquals(COMMANDE_KEY_COLUMNS + ",s05_libcom=libelle", history.getSortie());
        }

        @Test
        void onSave_formatDeterministe_identiqueSurPlusieursAppels() {
            for (int i = 0; i < 20; i++) {
                interceptor.onSave(commande("libelle"), null, null, null, NO_TYPES);
            }

            ArgumentCaptor<HistoryEntity> captor = ArgumentCaptor.forClass(HistoryEntity.class);
            verify(historyRepository, times(20)).save(captor.capture());
            assertEquals(1, captor.getAllValues().stream().map(HistoryEntity::getSortie).distinct().count());
        }

        @Test
        void onSave_separateurHomogene_sansEspaceApresLaVirgule() {
            interceptor.onSave(commande("libelle"), null, null, null, NO_TYPES);

            String sortie = captureSavedHistory().getSortie();
            assertFalse(sortie.contains(", "), "séparateur attendu : ',' (comme QueryAspect / SubstringSorterService)");
        }

        @Test
        void onSave_ignoreLesChampsSansColumnEtLesChampsTransient() {
            CommandeEntity commande = new CommandeEntity(new CommandeCompositeId("A", "org", "app", "code"),
                    "libelle", "REG01", Boolean.TRUE);

            interceptor.onSave(commande, null, null, null, NO_TYPES);

            String sortie = captureSavedHistory().getSortie();
            assertFalse(sortie.contains("REG01"), "le champ @Transient codreg ne doit pas être historisé");
            assertFalse(sortie.contains("true"), "le champ @Transient isNotAuthorisedToBeDeleted ne doit pas être historisé");
        }

        @Test
        void onSave_idSimple_historiseLesColonnesAnnotees() {
            interceptor.onSave(new SimpleIdEntity(7, "lib", "com", "ignore"), 7, null, null, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            // Colonnes hors clés de tri : ordre de déclaration des champs dans l'entité
            assertEquals("c99_ident=7,s99_libell=lib,s99_commen=com", history.getSortie());
        }

        @Test
        void onSave_valeurContenantUneVirgule_estConserveeIntacte() {
            interceptor.onSave(commande("A, B,C"), null, null, null, NO_TYPES);

            assertEquals(COMMANDE_KEY_COLUMNS + ",s05_libcom=A, B,C", captureSavedHistory().getSortie());
        }

        @Test
        void onSave_valeurNulle_estHistoriseeAvecLaChaineNull() {
            interceptor.onSave(commande(null), null, null, null, NO_TYPES);

            assertEquals(COMMANDE_KEY_COLUMNS + ",s05_libcom=null", captureSavedHistory().getSortie());
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // UPDATE
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class OnFlushDirty {

        private final String[] commandeProperties = {"id", "libelle", "codreg", "isNotAuthorisedToBeDeleted"};

        @Test
        void onFlushDirty_historiseUniquementLesColonnesModifiees() {
            CommandeEntity commande = commande("nouveau");
            Object[] previousState = {commande.getId(), "ancien", null, null};
            Object[] currentState = {commande.getId(), "nouveau", null, null};

            boolean modified = interceptor.onFlushDirty(commande, commande.getId(),
                    currentState, previousState, commandeProperties, NO_TYPES);

            assertFalse(modified);
            HistoryEntity history = captureSavedHistory();
            assertEquals(MyslogAction.UPDATE, history.getActionUtilisateur());
            assertEquals("s05_libcom=ancien", history.getEntree());
            assertEquals("s05_libcom=nouveau", history.getSortie());
        }

        @Test
        void onFlushDirty_idComposite_construitLaClauseWhereTrieeSurLesColonnesDeLId() {
            CommandeEntity commande = commande("nouveau");
            Object[] previousState = {commande.getId(), "ancien", null, null};

            interceptor.onFlushDirty(commande, commande.getId(),
                    new Object[4], previousState, commandeProperties, NO_TYPES);

            assertEquals("c05_codenv=A and c05_codorg=org and c05_codapp=app and c05_codcom=code",
                    captureSavedHistory().getCondition());
        }

        @Test
        void onFlushDirty_idSimple_construitLaClauseWhereAvecLaColonneId() {
            SimpleIdEntity entity = new SimpleIdEntity(7, "nouveau", "com", null);
            String[] properties = {"libelle", "commentaire", "nonPersiste"};
            Object[] previousState = {"ancien", "com", null};

            interceptor.onFlushDirty(entity, 7, new Object[3], previousState, properties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals("c99_ident=7", history.getCondition());
            assertEquals("s99_libell=ancien", history.getEntree());
            assertEquals("s99_libell=nouveau", history.getSortie());
        }

        @Test
        void onFlushDirty_plusieursColonnesModifiees_sontToutesHistorisees() {
            SimpleIdEntity entity = new SimpleIdEntity(7, "lib2", "com2", null);
            String[] properties = {"libelle", "commentaire", "nonPersiste"};
            Object[] previousState = {"lib1", "com1", null};

            interceptor.onFlushDirty(entity, 7, new Object[3], previousState, properties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals("s99_libell=lib1,s99_commen=com1", history.getEntree());
            assertEquals("s99_libell=lib2,s99_commen=com2", history.getSortie());
        }

        @Test
        void onFlushDirty_passageDeNullAValeur_historiseNullEnEntree() {
            SimpleIdEntity entity = new SimpleIdEntity(7, "lib", "com", null);
            String[] properties = {"libelle", "commentaire"};
            Object[] previousState = {"lib", null};

            interceptor.onFlushDirty(entity, 7, new Object[2], previousState, properties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals("s99_commen=null", history.getEntree());
            assertEquals("s99_commen=com", history.getSortie());
        }

        @Test
        void onFlushDirty_passageDeValeurANull_historiseNullEnSortie() {
            SimpleIdEntity entity = new SimpleIdEntity(7, "lib", null, null);
            String[] properties = {"libelle", "commentaire"};
            Object[] previousState = {"lib", "com"};

            interceptor.onFlushDirty(entity, 7, new Object[2], previousState, properties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals("s99_commen=com", history.getEntree());
            assertEquals("s99_commen=null", history.getSortie());
        }

        @Test
        void onFlushDirty_valeurNonString_estCompareeViaToString() {
            // previousState contient un Integer, la valeur courante est lue par réflexion puis convertie en String :
            // pas de faux positif si la valeur est identique.
            SimpleIdEntity entity = new SimpleIdEntity(7, "lib", "com", null);
            String[] properties = {"ident", "libelle"};
            Object[] previousState = {7, "lib"};

            interceptor.onFlushDirty(entity, 7, new Object[2], previousState, properties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertNull(history.getEntree());
            assertNull(history.getSortie());
        }

        @Test
        void onFlushDirty_aucuneDifference_enregistreUnHistoriqueSansEntreeNiSortie() {
            CommandeEntity commande = commande("libelle");
            Object[] state = {commande.getId(), "libelle", null, null};

            interceptor.onFlushDirty(commande, commande.getId(), state, state, commandeProperties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals(MyslogAction.UPDATE, history.getActionUtilisateur());
            assertNull(history.getEntree());
            assertNull(history.getSortie());
            assertNotNull(history.getCondition());
        }

        @Test
        void onFlushDirty_proprietesSansColonne_sontIgnorees() {
            // "id" (EmbeddedId), "codreg" et "isNotAuthorisedToBeDeleted" (@Transient) ne sont pas des colonnes :
            // une différence sur ces propriétés ne doit pas être historisée.
            CommandeEntity commande = new CommandeEntity(new CommandeCompositeId("A", "org", "app", "code"),
                    "libelle", "REG02", Boolean.TRUE);
            Object[] previousState = {new CommandeCompositeId("B", "x", "y", "z"), "libelle", "REG01", Boolean.FALSE};

            interceptor.onFlushDirty(commande, commande.getId(),
                    new Object[4], previousState, commandeProperties, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertNull(history.getEntree());
            assertNull(history.getSortie());
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // DELETE
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class OnDelete {

        @Test
        void onDelete_idComposite_historiseToutesLesColonnesEnEntreeEtLaClauseWhere() {
            CommandeEntity commande = commande("libelle");

            interceptor.onDelete(commande, commande.getId(), null, null, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals(MyslogAction.DELETE, history.getActionUtilisateur());
            assertEquals(COMMANDE_KEY_COLUMNS + ",s05_libcom=libelle", history.getEntree());
            assertNull(history.getSortie());
            assertEquals("c05_codenv=A and c05_codorg=org and c05_codapp=app and c05_codcom=code",
                    history.getCondition());
        }

        @Test
        void onDelete_idSimple_historiseLaClauseWhereAvecLaColonneId() {
            interceptor.onDelete(new SimpleIdEntity(7, "lib", "com", "ignore"), 7, null, null, NO_TYPES);

            HistoryEntity history = captureSavedHistory();
            assertEquals("c99_ident=7", history.getCondition());
            assertEquals("c99_ident=7,s99_libell=lib,s99_commen=com", history.getEntree());
        }

        @Test
        void onDelete_idTexte_construitLaClauseWhereSansGuillemets() {
            interceptor.onDelete(new Lot("L01"), "L01", null, null, NO_TYPES);

            assertEquals("c98_codlot=L01", captureSavedHistory().getCondition());
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Robustesse
    // ------------------------------------------------------------------------------------------------------------

    @Test
    void chaqueCallback_enregistreExactementUnHistorique() {
        CommandeEntity commande = commande("libelle");

        interceptor.onSave(commande, null, null, null, NO_TYPES);
        interceptor.onFlushDirty(commande, commande.getId(), new Object[4],
                new Object[]{commande.getId(), "ancien", null, null},
                new String[]{"id", "libelle", "codreg", "isNotAuthorisedToBeDeleted"}, NO_TYPES);
        interceptor.onDelete(commande, commande.getId(), null, null, NO_TYPES);

        ArgumentCaptor<HistoryEntity> captor = ArgumentCaptor.forClass(HistoryEntity.class);
        verify(historyRepository, times(3)).save(captor.capture());
        assertEquals(List.of(MyslogAction.INSERT, MyslogAction.UPDATE, MyslogAction.DELETE),
                captor.getAllValues().stream().map(HistoryEntity::getActionUtilisateur).collect(Collectors.toList()));
    }
}
