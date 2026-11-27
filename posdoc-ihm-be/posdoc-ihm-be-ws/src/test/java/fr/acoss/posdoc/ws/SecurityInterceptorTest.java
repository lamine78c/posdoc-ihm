package fr.acoss.posdoc.ws;

import fr.acoss.posdoc.context.Context;
import fr.acoss.posdoc.context.ContextHolder;
import fr.acoss.posdoc.model.Role;
import org.hibernate.Filter;
import org.hibernate.Session;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.persistence.EntityManager;
import javax.servlet.DispatcherType;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests unitaires du filtre {@link SecurityInterceptor} :
 * <ul>
 *     <li>activation des filtres Hibernate organisme / organisme+générique à partir du header {@code user.organismes}</li>
 *     <li>alimentation du {@link ContextHolder} (host, login, profil)</li>
 *     <li>nettoyage du {@link ContextHolder} en fin de requête (avec ou sans transaction active)</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class SecurityInterceptorTest {

    private static final String HEADER_ORGANISMES = "user.organismes";
    private static final String HEADER_LOGIN = "user.login";
    private static final String HEADER_PROFILE = "profile";

    @Mock
    private EntityManager entityManager;

    @Mock
    private Session session;

    @Mock
    private Filter organismeFilter;

    @Mock
    private Filter organismeRessourceFilter;

    private SecurityInterceptor interceptor;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    /** Contexte observé pendant l'exécution de la chaîne (c.-à-d. pendant le traitement de la requête). */
    private final AtomicReference<Context> contextDuringChain = new AtomicReference<>();
    private int chainCalls;
    private final FilterChain chain = (req, res) -> {
        chainCalls++;
        contextDuringChain.set(ContextHolder.getContext());
    };

    @BeforeEach
    void setUp() {
        interceptor = new SecurityInterceptor();
        ReflectionTestUtils.setField(interceptor, "entityManager", entityManager);

        request = new MockHttpServletRequest("GET", "/graphql");
        request.setDispatcherType(DispatcherType.REQUEST);
        request.setRemoteHost("poste-01");
        response = new MockHttpServletResponse();
        chainCalls = 0;
        ContextHolder.unload();
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        ContextHolder.unload();
    }

    private void stubHibernateFilters() {
        when(entityManager.unwrap(Session.class)).thenReturn(session);
        when(session.enableFilter("organismeFilter")).thenReturn(organismeFilter);
        when(session.enableFilter("organismeRessourceFilter")).thenReturn(organismeRessourceFilter);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Filtres Hibernate par organisme
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class FiltresOrganisme {

        @Test
        void plusieursOrganismes_activeLesDeuxFiltresAvecLesBonsParametres() throws Exception {
            stubHibernateFilters();
            request.addHeader(HEADER_ORGANISMES, "117,750");

            interceptor.doFilter(request, response, chain);

            verify(organismeFilter).setParameterList("organisme", List.of("117", "750"));
            verify(organismeRessourceFilter).setParameterList("organismesAndGeneric", List.of("117", "750", "999"));
            assertEquals(1, chainCalls);
        }

        @Test
        void unSeulOrganisme_ajouteLOrganismeGeneriquePourLesRessources() throws Exception {
            stubHibernateFilters();
            request.addHeader(HEADER_ORGANISMES, "117");

            interceptor.doFilter(request, response, chain);

            verify(organismeFilter).setParameterList("organisme", List.of("117"));
            verify(organismeRessourceFilter).setParameterList("organismesAndGeneric", List.of("117", "999"));
        }

        @Test
        void organismesAvecEspaces_sontNettoyesAvantActivationDesFiltres() throws Exception {
            stubHibernateFilters();
            request.addHeader(HEADER_ORGANISMES, " 117 , 750,  967 ");

            interceptor.doFilter(request, response, chain);

            verify(organismeFilter).setParameterList("organisme", List.of("117", "750", "967"));
            verify(organismeRessourceFilter).setParameterList("organismesAndGeneric", List.of("117", "750", "967", "999"));
        }

        @Test
        void headerNeContenantQueDesEspaces_activeQuandMemeLesFiltres() throws Exception {
            // Non-régression sécurité : un header "blanc" ne doit pas désactiver le cloisonnement par organisme
            stubHibernateFilters();
            request.addHeader(HEADER_ORGANISMES, "   ");

            interceptor.doFilter(request, response, chain);

            verify(organismeFilter).setParameterList("organisme", List.of(""));
            verify(organismeRessourceFilter).setParameterList("organismesAndGeneric", List.of("", "999"));
        }

        @Test
        void headerVirguleSeule_activeLesFiltresAvecUneListeNonVide() throws Exception {
            stubHibernateFilters();
            request.addHeader(HEADER_ORGANISMES, ",");

            interceptor.doFilter(request, response, chain);

            verify(organismeFilter).setParameterList("organisme", List.of("", ""));
        }

        @Test
        void filtresActivesAvantLAppelDeLaChaine() throws Exception {
            stubHibernateFilters();
            request.addHeader(HEADER_ORGANISMES, "117");
            FilterChain mockChain = mock(FilterChain.class);

            interceptor.doFilter(request, response, mockChain);

            InOrder inOrder = inOrder(session, organismeFilter, organismeRessourceFilter, mockChain);
            inOrder.verify(session).enableFilter("organismeFilter");
            inOrder.verify(organismeFilter).setParameterList("organisme", List.of("117"));
            inOrder.verify(session).enableFilter("organismeRessourceFilter");
            inOrder.verify(organismeRessourceFilter).setParameterList("organismesAndGeneric", List.of("117", "999"));
            inOrder.verify(mockChain).doFilter(request, response);
        }

        @Test
        void headerAbsent_aucunFiltreActive() throws Exception {
            interceptor.doFilter(request, response, chain);

            verifyNoInteractions(entityManager);
            assertEquals(1, chainCalls);
        }

        @Test
        void headerVide_aucunFiltreActive() throws Exception {
            request.addHeader(HEADER_ORGANISMES, "");

            interceptor.doFilter(request, response, chain);

            verifyNoInteractions(entityManager);
            assertEquals(1, chainCalls);
        }

        @ParameterizedTest
        @ValueSource(strings = {"OPTIONS", "options", "Options"})
        void requetePreflightOptions_aucunFiltreActiveMaisChaineAppelee(String method) throws Exception {
            request.setMethod(method);
            request.addHeader(HEADER_ORGANISMES, "117");

            interceptor.doFilter(request, response, chain);

            verifyNoInteractions(entityManager);
            assertEquals(1, chainCalls);
        }

        @ParameterizedTest
        @ValueSource(strings = {"GET", "POST", "PUT", "DELETE"})
        void autresMethodes_activentLesFiltres(String method) throws Exception {
            stubHibernateFilters();
            request.setMethod(method);
            request.addHeader(HEADER_ORGANISMES, "117");

            interceptor.doFilter(request, response, chain);

            verify(organismeFilter).setParameterList("organisme", List.of("117"));
        }

        @Test
        void dispatchErreur_aucunFiltreActiveMaisChaineAppelee() throws Exception {
            // En cas d'erreur, le conteneur repasse dans le filtre avec DispatcherType.ERROR : pas de double activation.
            request.setDispatcherType(DispatcherType.ERROR);
            request.addHeader(HEADER_ORGANISMES, "117");

            interceptor.doFilter(request, response, chain);

            verifyNoInteractions(entityManager);
            assertEquals(1, chainCalls);
        }

        @Test
        void dispatchForward_aucunFiltreActive() throws Exception {
            request.setDispatcherType(DispatcherType.FORWARD);
            request.addHeader(HEADER_ORGANISMES, "117");

            interceptor.doFilter(request, response, chain);

            verifyNoInteractions(entityManager);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Découpage du header user.organismes
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class ParseOrganismes {

        @Test
        void organismeUnique() {
            assertEquals(List.of("117"), SecurityInterceptor.parseOrganismes("117"));
        }

        @Test
        void plusieursOrganismesSansEspace() {
            assertEquals(List.of("117", "750"), SecurityInterceptor.parseOrganismes("117,750"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"117, 750", "117 ,750", " 117,750 ", "117 , 750", "\t117,\t750"})
        void espacesAutourDesOrganismes_sontSupprimes(String header) {
            assertEquals(List.of("117", "750"), SecurityInterceptor.parseOrganismes(header));
        }

        @Test
        void espacesInternes_sontConserves() {
            // Seuls les espaces en début et en fin de chaque organisme sont retirés
            assertEquals(List.of("1 7"), SecurityInterceptor.parseOrganismes(" 1 7 "));
        }

        @Test
        void elementsVides_sontConservesPourResterRestrictif() {
            assertEquals(List.of("117", "", "750"), SecurityInterceptor.parseOrganismes("117,,750"));
            assertEquals(List.of("117", ""), SecurityInterceptor.parseOrganismes("117,"));
            assertEquals(List.of(""), SecurityInterceptor.parseOrganismes(" "));
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Contexte utilisateur
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class ContexteUtilisateur {

        @Test
        void headersPresents_alimententLeContextePendantLaRequete() throws Exception {
            request.addHeader(HEADER_LOGIN, "jdoe");
            request.addHeader(HEADER_PROFILE, "NAT_ADMINISTRATEUR");

            interceptor.doFilter(request, response, chain);

            Context context = contextDuringChain.get();
            assertNotNull(context);
            assertEquals("poste-01", context.getHost());
            assertEquals("jdoe", context.getUser());
            assertEquals(Role.NAT_ADMINISTRATEUR, context.getProfile());
        }

        @Test
        void profil_estInsensibleALaCasseEtAuxEspaces() throws Exception {
            request.addHeader(HEADER_PROFILE, "  cne ");

            interceptor.doFilter(request, response, chain);

            assertEquals(Role.CNE, contextDuringChain.get().getProfile());
        }

        @Test
        void profilInconnu_donneUnknown() throws Exception {
            request.addHeader(HEADER_PROFILE, "SUPER_ADMIN");

            interceptor.doFilter(request, response, chain);

            assertEquals(Role.UNKNOWN, contextDuringChain.get().getProfile());
        }

        @Test
        void headersAbsents_conserventLesValeursParDefaut() throws Exception {
            interceptor.doFilter(request, response, chain);

            Context context = contextDuringChain.get();
            assertEquals("poste-01", context.getHost());
            assertEquals("UNKNOWN", context.getUser());
            assertEquals(Role.UNKNOWN, context.getProfile());
        }

        @Test
        void headersVides_conserventLesValeursParDefaut() throws Exception {
            request.addHeader(HEADER_LOGIN, "");
            request.addHeader(HEADER_PROFILE, "");

            interceptor.doFilter(request, response, chain);

            Context context = contextDuringChain.get();
            assertEquals("UNKNOWN", context.getUser());
            assertEquals(Role.UNKNOWN, context.getProfile());
        }

        @Test
        void requeteOptions_alimenteQuandMemeLeContexte() throws Exception {
            request.setMethod("OPTIONS");
            request.addHeader(HEADER_LOGIN, "jdoe");

            interceptor.doFilter(request, response, chain);

            assertEquals("jdoe", contextDuringChain.get().getUser());
        }

        @Test
        void unNouveauContexteEstCreeAChaqueRequete() throws Exception {
            Context previous = Context.builder().user("ancien").build();
            ContextHolder.setContext(previous);
            request.addHeader(HEADER_LOGIN, "jdoe");

            interceptor.doFilter(request, response, chain);

            assertNotSame(previous, contextDuringChain.get());
            assertEquals("jdoe", contextDuringChain.get().getUser());
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Nettoyage du contexte
    // ------------------------------------------------------------------------------------------------------------

    @Nested
    class NettoyageContexte {

        @Test
        void sansTransactionActive_leContexteEstNettoyeEnFinDeRequete() throws Exception {
            request.addHeader(HEADER_LOGIN, "jdoe");

            interceptor.doFilter(request, response, chain);

            assertEquals("jdoe", contextDuringChain.get().getUser());
            // ContextHolder.getContext() recrée un contexte vierge si le ThreadLocal a été vidé
            assertNotSame(contextDuringChain.get(), ContextHolder.getContext());
            assertEquals("UNKNOWN", ContextHolder.getContext().getUser());
        }

        @Test
        void exceptionDansLaChaine_estPropageeEtLeContexteEstNettoye() throws Exception {
            request.addHeader(HEADER_LOGIN, "jdoe");
            FilterChain failingChain = mock(FilterChain.class);
            ServletException error = new ServletException("boom");
            doThrow(error).when(failingChain).doFilter(any(), any());

            ServletException thrown = assertThrows(ServletException.class,
                    () -> interceptor.doFilter(request, response, failingChain));

            assertSame(error, thrown);
            assertEquals("UNKNOWN", ContextHolder.getContext().getUser());
        }

        @Test
        void runtimeExceptionDansLaChaine_leContexteEstNettoye() throws IOException, ServletException {
            request.addHeader(HEADER_LOGIN, "jdoe");
            FilterChain failingChain = mock(FilterChain.class);
            doThrow(new IllegalStateException("boom")).when(failingChain).doFilter(any(), any());

            assertThrows(IllegalStateException.class, () -> interceptor.doFilter(request, response, failingChain));

            assertEquals("UNKNOWN", ContextHolder.getContext().getUser());
        }

        @Test
        void avecTransactionActive_leContexteEstNettoyeSeulementApresLaFinDeLaTransaction() throws Exception {
            TransactionSynchronizationManager.initSynchronization();
            request.addHeader(HEADER_LOGIN, "jdoe");

            interceptor.doFilter(request, response, chain);

            // Le contexte doit rester disponible (ex : ActionInterceptor au flush/commit de la transaction)
            assertSame(contextDuringChain.get(), ContextHolder.getContext());
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            assertEquals(1, synchronizations.size());

            synchronizations.get(0).afterCompletion(TransactionSynchronization.STATUS_COMMITTED);

            assertEquals("UNKNOWN", ContextHolder.getContext().getUser());
        }

        @Test
        void avecTransactionActive_leContexteEstAussiNettoyeEnCasDeRollback() throws Exception {
            TransactionSynchronizationManager.initSynchronization();
            request.addHeader(HEADER_LOGIN, "jdoe");

            interceptor.doFilter(request, response, chain);
            TransactionSynchronizationManager.getSynchronizations().get(0)
                    .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

            assertEquals("UNKNOWN", ContextHolder.getContext().getUser());
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Requêtes non HTTP
    // ------------------------------------------------------------------------------------------------------------

    @Test
    void requeteNonHttp_laChaineNEstPasAppelee() throws Exception {
        // Comportement actuel : une requête/réponse non HTTP n'est ni enrichie ni transmise à la chaîne.
        // (Cas théorique dans un conteneur HTTP ; ce test documente le comportement existant.)
        ServletRequest servletRequest = mock(ServletRequest.class);
        ServletResponse servletResponse = mock(ServletResponse.class);
        FilterChain mockChain = mock(FilterChain.class);

        interceptor.doFilter(servletRequest, servletResponse, mockChain);

        verifyNoInteractions(mockChain, entityManager, servletRequest);
    }

    @Test
    void reponseNonHttp_laChaineNEstPasAppelee() throws Exception {
        FilterChain mockChain = mock(FilterChain.class);

        interceptor.doFilter(request, mock(ServletResponse.class), mockChain);

        verifyNoInteractions(mockChain, entityManager);
    }
}
