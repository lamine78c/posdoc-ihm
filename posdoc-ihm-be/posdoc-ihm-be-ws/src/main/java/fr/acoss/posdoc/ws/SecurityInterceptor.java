package fr.acoss.posdoc.ws;

import fr.acoss.posdoc.context.Context;
import fr.acoss.posdoc.context.ContextHolder;
import fr.acoss.posdoc.types.Constantes;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class SecurityInterceptor implements Filter {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {

        if (req instanceof HttpServletRequest && res instanceof HttpServletResponse) {
            final var request = (HttpServletRequest) req;
            final var response = (HttpServletResponse) res;
            //Intercepter uniquement les requête (interceptor éxecuté 2 fois si il y a une erreur)
            // Ne pas intercepter les requêtes OPTIONS
            if (request.getDispatcherType() == DispatcherType.REQUEST && !request.getMethod().equalsIgnoreCase("OPTIONS")) {
                String userOrganismesHeader = request.getHeader("user.organismes");
                if (userOrganismesHeader != null && !userOrganismesHeader.isEmpty()) {
                    List<String> organismes = parseOrganismes(userOrganismesHeader);
                    Session session = entityManager.unwrap(Session.class);
                    enableOrgnanismeFilter(organismes, session);
                    enableOrganismeRessourceFilter(organismes, session);
                }
            }
            addContext(request);
            try {
                chain.doFilter(request, response);
            } finally {
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(
                            new TransactionSynchronization() {
                                @Override public void afterCompletion(int status) {
                                    ContextHolder.unload();
                                }
                            });
                } else {
                    ContextHolder.unload();
                }
            }
        }

    }

    /**
     * Découpe le header "user.organismes" ("117, 750") en liste d'organismes sans espaces superflus.
     * Les éléments vides ne sont volontairement pas supprimés : un header ne contenant que des espaces
     * active quand même les filtres (aucun organisme ne correspond) au lieu de désactiver le cloisonnement
     * (split avec limite -1 : un header "," donne ["", ""] et non une liste vide, qui produirait un "in ()" invalide).
     */
    static List<String> parseOrganismes(final String userOrganismesHeader) {
        return Arrays.stream(userOrganismesHeader.split(",", -1))
                .map(String::trim)
                .collect(Collectors.toList());
    }

    private static void enableOrganismeRessourceFilter(final List<String> organismes, final Session session) {
        List<String> organismesAndGeneric = new ArrayList<>(organismes);
        organismesAndGeneric.add(Constantes.GENERIC_ORGANISME);
        org.hibernate.Filter filter = session.enableFilter("organismeRessourceFilter");
        filter.setParameterList("organismesAndGeneric", organismesAndGeneric);
    }

    private static void enableOrgnanismeFilter(final List<String> organismes, final Session session) {
        org.hibernate.Filter filter = session.enableFilter("organismeFilter");
        filter.setParameterList("organisme", organismes);
    }

    private void addContext(final ServletRequest request) {
        Context context = new Context();
        context.setHost(request.getRemoteHost());
        ContextHolder.setContext(context);

        if (request instanceof HttpServletRequest) {
            String userLogin = ((HttpServletRequest) request).getHeader("user.login");
            if (userLogin != null && !userLogin.isEmpty()) {
                context.setUser(userLogin);
            }
            String userProfile = ((HttpServletRequest) request).getHeader("profile");
            if (userProfile != null && !userProfile.isEmpty()) {
                context.setProfileFromString(userProfile);
            }
        }
    }
}
