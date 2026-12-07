package com.utn.corralon.features.geocoding.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.TooManyRequestsException;
import com.utn.corralon.features.geocoding.config.GeocodingProperties;
import com.utn.corralon.features.geocoding.dto.GeocodingResponseDTO;
import com.utn.corralon.features.geocoding.dto.GeocodingResultDTO;
import com.utn.corralon.features.geocoding.provider.AutocompleteQuery;
import com.utn.corralon.features.geocoding.provider.GeocodedPlace;
import com.utn.corralon.features.geocoding.provider.GeocodingProvider;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Validacion, prioridad, memoria y limites, con un proveedor simulado. */
class GeocodingServiceTest {

    private static final class MovingClock extends Clock {
        private Instant now = Instant.parse("2026-12-03T12:00:00Z");

        void advance(Duration amount) {
            now = now.plus(amount);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private GeocodingProvider provider;
    private MovingClock clock;
    private GeocodingService service;

    @BeforeEach
    void setUp() {
        provider = mock(GeocodingProvider.class);
        when(provider.attribution()).thenReturn("atribucion");
        when(provider.search(anyString(), anyInt())).thenReturn(List.of());
        when(provider.reverse(any(), any())).thenReturn(List.of());
        clock = new MovingClock();
        service = service(1000, 1000, 1000);
    }

    private GeocodingService service(int perUser, int perSecond, int perDay) {
        return new GeocodingService(provider, new GeocodingProperties("clave", null, null, null, Duration.ofMinutes(10),
                100, perUser, perSecond, perDay, null, null, null), clock);
    }

    private static GeocodedPlace place(String city, String country) {
        return new GeocodedPlace(city, null, null, city, null, null, country, BigDecimal.ONE, BigDecimal.ONE, "street");
    }

    // ------------------------------------------------------------- resultados

    @Test
    void marDelPlataComesFirst_thenTheRestOfArgentina_keepingTheProviderOrder() {
        when(provider.search(anyString(), anyInt())).thenReturn(List.of(place("Montevideo", "UY"),
                place("Rosario", "AR"), place("MAR DEL PLÁTA", "AR"), place("Balcarce", "AR"), place(null, null)));

        GeocodingResponseDTO response = service.search("ana", "colon 1000", 8);

        assertThat(response.results()).extracting(GeocodingResultDTO::city)
                .containsExactly("MAR DEL PLÁTA", "Rosario", "Balcarce", "Montevideo", null);
        assertThat(response.attribution()).isEqualTo("atribucion");
    }

    @Test
    void theNumberOfResultsIsLimited() {
        when(provider.search(anyString(), anyInt())).thenReturn(List.of(place("a", "AR"), place("b", "AR"), place("c", "AR")));

        assertThat(service.search("ana", "colon", 2).results()).hasSize(2);
        service.search("ana", "otra cosa", null);

        verify(provider).search("colon", 2);
        verify(provider).search("otra cosa", GeocodingService.DEFAULT_LIMIT);
    }

    @Test
    void noResultsIsASuccessfulEmptyAnswer() {
        assertThat(service.search("ana", "no existe", null).results()).isEmpty();
        assertThat(service.reverse("ana", BigDecimal.ZERO, BigDecimal.ZERO).results()).isEmpty();
    }

    // ------------------------------------------------------------- sugerencias

    private static GeocodedPlace suggestion(String formatted, String precision) {
        return new GeocodedPlace(formatted, null, null, "Mar del Plata", null, null, "AR", BigDecimal.ONE,
                BigDecimal.TEN, precision);
    }

    /** El proveedor simulado responde segun la consulta; se devuelven las que recibio. */
    private List<AutocompleteQuery> answering(Function<AutocompleteQuery, List<GeocodedPlace>> answer) {
        List<AutocompleteQuery> calls = new ArrayList<>();
        when(provider.autocomplete(any())).thenAnswer(invocation -> {
            AutocompleteQuery query = invocation.getArgument(0);
            calls.add(query);
            return answer.apply(query);
        });
        return calls;
    }

    private List<String> suggested(String text) {
        return service.autocomplete("ana", text, null).results().stream().map(GeocodingResultDTO::formatted).toList();
    }

    @Test
    void aPartialNameIsSearchedOnceAroundMarDelPlata_withoutTypeFilter() {
        List<AutocompleteQuery> calls = answering(q -> List.of(suggestion("Avenida Colón", "street"),
                suggestion("Avenida Colón", "street"), suggestion("Colombia", "street")));

        assertThat(suggested("Colo")).containsExactly("Avenida Colón", "Colombia");

        assertThat(calls).containsExactly(new AutocompleteQuery("Colo", null, -38.0023, -57.5575,
                GeocodingService.LOCAL_RADIUS_METERS, GeocodingService.PROVIDER_LIMIT));
    }

    @Test
    void whenAFullNameBringsNoStreet_theStreetsAreRequestedAndListedFirst() {
        List<AutocompleteQuery> calls = answering(q -> "street".equals(q.type())
                ? List.of(suggestion("Avenida Colón", "street")) : List.of(suggestion("Colonia Chapadmalal", "city")));

        assertThat(suggested("Colón")).containsExactly("Avenida Colón", "Colonia Chapadmalal");
        assertThat(calls).extracting(AutocompleteQuery::type).containsExactly(null, "street");
        assertThat(calls).allMatch(q -> q.radiusMeters() == GeocodingService.LOCAL_RADIUS_METERS);
    }

    @Test
    void withAHouseNumberThereIsNoStreetFilter_butANumberInTheNameDoesNotCount() {
        List<AutocompleteQuery> calls = answering(q -> List.of(suggestion("Plaza", "amenity")));

        suggested("Uruguay 159");
        assertThat(calls).hasSize(1);

        suggested("9 de Julio");
        assertThat(calls).hasSize(3);
    }

    @Test
    void onlyWhenThereIsNothingNearbyTheSearchCoversArgentina_andIsNotRepeated() {
        List<AutocompleteQuery> calls = answering(q -> List.of());

        assertThat(suggested("zzzz")).isEmpty();
        assertThat(suggested("  ZZZZ ")).isEmpty();

        assertThat(calls).extracting(AutocompleteQuery::radiusMeters)
                .containsExactly(GeocodingService.LOCAL_RADIUS_METERS, 0);
        assertThat(calls.get(1).latitude()).isNull();
    }

    @Test
    void aLocalityAfterACommaSetsTheArea_andMarDelPlataIsNotSearched() {
        List<AutocompleteQuery> calls = answering(q -> "city".equals(q.type())
                ? List.of(suggestion("Balcarce", "city")) : List.of(suggestion("Colón, Balcarce", "street")));

        assertThat(suggested("Colón, Balcarce")).containsExactly("Colón, Balcarce");

        assertThat(calls).extracting(AutocompleteQuery::text).containsExactly("Balcarce", "Colón");
        assertThat(calls.get(1).latitude()).isEqualTo(1.0);
        assertThat(calls.get(1).longitude()).isEqualTo(10.0);
        assertThat(calls.get(1).radiusMeters()).isEqualTo(GeocodingService.LOCALITY_RADIUS_METERS);
    }

    @Test
    void nothingInThatLocalityIsAnEmptyAnswer_notResultsFromElsewhere() {
        List<AutocompleteQuery> calls = answering(q -> "city".equals(q.type())
                ? List.of(suggestion("Balcarce", "city")) : List.of());

        assertThat(suggested("Colón, Balcarce")).isEmpty();
        assertThat(calls).hasSize(2);
    }

    @Test
    void anUnknownLocalityFallsBackToTheWholeTextInArgentina() {
        List<AutocompleteQuery> calls = answering(q -> List.of());

        suggested("Colón, Xyzw");

        assertThat(calls).extracting(AutocompleteQuery::text).containsExactly("Xyzw", "Colón, Xyzw");
        assertThat(calls.get(1).radiusMeters()).isZero();
    }

    @Test
    void marDelPlataAfterTheCommaOrACommaBeforeTheNumberStayLocal() {
        List<AutocompleteQuery> calls = answering(q -> List.of(suggestion("x", "building")));

        suggested("Colón 1000, Mar del Plata");
        suggested("Uruguay, 159");
        suggested("Salta, Ma");

        assertThat(calls).extracting(AutocompleteQuery::text)
                .containsExactly("Colón 1000", "Uruguay 159", "Salta Ma");
        assertThat(calls).allMatch(q -> q.radiusMeters() == GeocodingService.LOCAL_RADIUS_METERS);
    }

    @Test
    void autocompleteValidatesLimitsAndPropagatesFailures() {
        assertThatThrownBy(() -> service.autocomplete("ana", "ab", null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.autocomplete("ana", "colon", 9)).isInstanceOf(BadRequestException.class);
        verify(provider, never()).autocomplete(any());

        when(provider.autocomplete(any())).thenThrow(new GeocodingUnavailableException(Reason.TIMEOUT));

        assertThatThrownBy(() -> service.autocomplete("ana", "colon", null))
                .isInstanceOfSatisfying(GeocodingUnavailableException.class,
                        ex -> assertThat(ex.getReason()).isEqualTo(Reason.TIMEOUT));
    }

    // ------------------------------------------------------------- validacion

    @Test
    void invalidParametersNeverReachTheProvider() {
        for (String text : new String[]{null, "", "  ", "ab", " a \n b ".substring(0, 3), "x".repeat(201)}) {
            assertThatThrownBy(() -> service.search("ana", text, null)).isInstanceOf(BadRequestException.class);
        }
        for (int limit : new int[]{0, -1, 9}) {
            assertThatThrownBy(() -> service.search("ana", "colon", limit)).isInstanceOf(BadRequestException.class);
        }
        for (String[] point : new String[][]{{"90.1", "0"}, {"0", "-180.1"}, {"1e999999999", "0"}, {"1e-999999999", "0"}}) {
            assertThatThrownBy(() -> service.reverse("ana", new BigDecimal(point[0]), new BigDecimal(point[1])))
                    .isInstanceOf(BadRequestException.class);
        }

        verify(provider, never()).search(anyString(), anyInt());
        verify(provider, never()).reverse(any(), any());
    }

    @Test
    void spacesAndControlCharactersAreNormalized_andCoordinatesRounded() {
        service.search("ana", "  Colón \t\r\n  1000 ", null);
        service.reverse("ana", new BigDecimal("-38.00554449"), new BigDecimal("-57.5426005"));

        verify(provider).search("Colón 1000", 5);
        verify(provider).reverse(new BigDecimal("-38.005544"), new BigDecimal("-57.542601"));
    }

    // ------------------------------------------------------------- memoria

    @Test
    void repeatedQueriesDoNotCallTheProviderAgain_untilTheyExpire() {
        service.search("ana", "Colón 1000", null);
        service.search("beto", "  colón   1000 ", null);
        service.reverse("ana", new BigDecimal("-38.0055000"), BigDecimal.ONE);
        service.reverse("ana", new BigDecimal("-38.0055001"), BigDecimal.ONE);

        verify(provider).search(anyString(), anyInt());
        verify(provider).reverse(any(), any());

        clock.advance(Duration.ofMinutes(10));
        service.search("ana", "Colón 1000", null);

        verify(provider, times(2)).search(anyString(), anyInt());
    }

    @Test
    void errorsAreNotRemembered() {
        when(provider.search(anyString(), anyInt()))
                .thenThrow(new GeocodingUnavailableException(Reason.TIMEOUT))
                .thenReturn(List.of(place("a", "AR")));

        assertThatThrownBy(() -> service.search("ana", "colon", null)).isInstanceOf(GeocodingUnavailableException.class);

        assertThat(service.search("ana", "colon", null).results()).hasSize(1);
    }

    // ------------------------------------------------------------- limites

    @Test
    void eachUserHasAPerMinuteLimit_countingAlsoRememberedAnswers() {
        service = service(2, 1000, 1000);
        service.search("ana", "colon", null);
        service.search("ana", "colon", null);

        assertThatThrownBy(() -> service.search("ana", "colon", null))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isEqualTo(60));
        service.search("beto", "colon", null);

        clock.advance(Duration.ofMinutes(1));
        service.search("ana", "colon", null);
    }

    @Test
    void theProviderIsNeverCalledMoreThanThePlanAllows() {
        service = service(1000, 2, 3);
        service.search("ana", "uno", null);
        service.search("beto", "dos", null);

        assertThatThrownBy(() -> service.search("caro", "tres", null)).isInstanceOf(TooManyRequestsException.class);

        clock.advance(Duration.ofSeconds(1));
        service.search("caro", "tres", null);
        clock.advance(Duration.ofSeconds(1));
        assertThatThrownBy(() -> service.search("dani", "cuatro", null)).isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("diario");
        // Lo ya consultado se sigue respondiendo sin gastar.
        service.search("dani", "uno", null);

        verify(provider, times(3)).search(anyString(), anyInt());
    }

    @Test
    void afterTheProviderReportsItsQuota_itIsNotCalledForAWhile() {
        when(provider.search(anyString(), anyInt()))
                .thenThrow(new GeocodingUnavailableException(Reason.QUOTA_EXCEEDED))
                .thenReturn(List.of());

        for (String text : new String[]{"uno", "dos"}) {
            assertThatThrownBy(() -> service.search("ana", text, null))
                    .isInstanceOfSatisfying(GeocodingUnavailableException.class,
                            ex -> assertThat(ex.getReason()).isEqualTo(Reason.QUOTA_EXCEEDED));
        }
        verify(provider).search(anyString(), anyInt());

        clock.advance(GeocodingService.QUOTA_PAUSE);
        service.search("ana", "tres", null);
    }
}
