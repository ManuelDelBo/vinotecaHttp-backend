package com.utn.corralon.features.address.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.features.address.dto.AddressRequestDTO;
import com.utn.corralon.features.address.entity.AddressEntity;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reglas de la ubicacion opcional de una direccion: alta, edicion y compatibilidad con clientes anteriores. */
class AddressLocationRulesTest {

    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 12, 3, 10, 0, 0, 123_456_789);
    private static final LocalDateTime LATER = FIRST.plusDays(1);

    /** Lo que manda el Angular actual: sin ningun campo nuevo. */
    private static AddressRequestDTO.AddressRequestDTOBuilder legacy() {
        return AddressRequestDTO.builder().street("San Martín").streetNumber("1234").city("Mar del Plata").zipCode("7600");
    }

    private static AddressRequestDTO.AddressRequestDTOBuilder withPoint(String latitude, String longitude) {
        return legacy().latitude(new BigDecimal(latitude)).longitude(new BigDecimal(longitude)).locationConfirmed(true);
    }

    private static AddressEntity saved(AddressRequestDTO dto) {
        AddressEntity address = new AddressEntity();
        AddressLocationRules.apply(address, dto, FIRST);
        return address;
    }

    private static AddressEntity located() {
        return saved(withPoint("-38.005500", "-57.542600").province("Buenos Aires").countryCode("AR").build());
    }

    private static void assertNoPoint(AddressEntity address) {
        assertThat(address.getLatitude()).isNull();
        assertThat(address.getLongitude()).isNull();
        assertThat(address.getLocationConfirmedAt()).isNull();
    }

    // ------------------------------------------------------------- alta

    @Test
    void anAddressWithoutLocationIsValid() {
        AddressEntity address = saved(legacy().build());

        assertThat(address.getStreet()).isEqualTo("San Martín");
        assertThat(address.getProvince()).isNull();
        assertThat(address.getCountryCode()).isNull();
        assertThat(address.getActive()).isTrue();
        assertNoPoint(address);
    }

    @Test
    void aConfirmedPointIsRoundedAndDatedByTheServer() {
        AddressEntity address = saved(withPoint("-38.00554449", "-57.5426005").province("  Buenos Aires  ")
                .countryCode(" ar ").build());

        assertThat(address.getLatitude()).isEqualTo(new BigDecimal("-38.005544"));
        assertThat(address.getLongitude()).isEqualTo(new BigDecimal("-57.542601"));
        assertThat(address.getLocationConfirmedAt()).isEqualTo(LocalDateTime.of(2026, 12, 3, 10, 0, 0, 123_456_000));
        assertThat(address.getProvince()).isEqualTo("Buenos Aires");
        assertThat(address.getCountryCode()).isEqualTo("AR");
    }

    @Test
    void incompleteOrUnconfirmedLocationsAreRejected_withoutTouchingTheAddress() {
        AddressRequestDTO[] invalid = {
                legacy().latitude(BigDecimal.ONE).locationConfirmed(true).build(),
                legacy().longitude(BigDecimal.ONE).locationConfirmed(true).build(),
                legacy().latitude(BigDecimal.ONE).longitude(BigDecimal.ONE).build(),
                legacy().latitude(BigDecimal.ONE).longitude(BigDecimal.ONE).locationConfirmed(false).build(),
                legacy().locationConfirmed(true).build()
        };

        for (AddressRequestDTO dto : invalid) {
            AddressEntity address = located();
            dto.setStreet("Otra calle");

            assertThatThrownBy(() -> AddressLocationRules.apply(address, dto, LATER))
                    .isInstanceOf(BadRequestException.class);
            assertThat(address.getStreet()).isEqualTo("San Martín");
            assertThat(address.getLatitude()).isEqualByComparingTo("-38.0055");
        }
    }

    // ------------------------------------------------------------- edicion

    @Test
    void aNewConfirmedPointReplacesTheOldOne_withANewDate() {
        AddressEntity address = located();

        AddressLocationRules.apply(address, withPoint("-38.100000", "-57.600000").build(), LATER);

        assertThat(address.getLatitude()).isEqualByComparingTo("-38.1");
        assertThat(address.getLocationConfirmedAt().toLocalDate()).isEqualTo(LATER.toLocalDate());
    }

    @Test
    void theSamePointKeepsItsOriginalDate() {
        AddressEntity address = located();

        AddressLocationRules.apply(address, withPoint("-38.0055", "-57.5426").build(), LATER);

        assertThat(address.getLocationConfirmedAt().toLocalDate()).isEqualTo(FIRST.toLocalDate());
    }

    @Test
    void aLegacyUpdateKeepsPointProvinceAndCountry_whenTheLocationTextDoesNotChange() {
        AddressEntity address = located();

        AddressLocationRules.apply(address, legacy().floor("3").apartmentNumber("B")
                .street("  san   MARTÍN ").build(), LATER);

        assertThat(address.getFloor()).isEqualTo("3");
        assertThat(address.getProvince()).isEqualTo("Buenos Aires");
        assertThat(address.getCountryCode()).isEqualTo("AR");
        assertThat(address.getLatitude()).isEqualByComparingTo("-38.0055");
        assertThat(address.getLocationConfirmedAt()).isNotNull();
    }

    @Test
    void changingAnyPartOfTheLocationTextRemovesThePoint() {
        AddressRequestDTO[] changes = {
                legacy().street("Belgrano").build(),
                legacy().streetNumber("1235").build(),
                legacy().city("Balcarce").build(),
                legacy().zipCode("7620").build(),
                legacy().province("Córdoba").build(),
                legacy().countryCode("UY").build(),
                legacy().province("").build()
        };

        for (AddressRequestDTO change : changes) {
            AddressEntity address = located();

            AddressLocationRules.apply(address, change, LATER);

            assertNoPoint(address);
        }
    }

    @Test
    void anExplicitFalseRemovesThePoint() {
        AddressEntity address = located();

        AddressLocationRules.apply(address, legacy().locationConfirmed(false).build(), LATER);

        assertNoPoint(address);
        assertThat(address.getProvince()).isEqualTo("Buenos Aires");
    }

    @Test
    void blankValuesClearProvinceAndCountry() {
        AddressEntity address = located();

        AddressLocationRules.apply(address, legacy().province("   ").countryCode("").build(), LATER);

        assertThat(address.getProvince()).isNull();
        assertThat(address.getCountryCode()).isNull();
    }

    // ------------------------------------------------------------- validacion del request

    @Test
    void theRequestLimitsRangesLengthsAndCountryFormat_butNotTheZipCodeFormat() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        assertThat(validator.validate(legacy().zipCode("C1001 abc").countryCode("").province("").build())).isEmpty();
        assertThat(validator.validate(withPoint("-90", "180").countryCode("AR").build())).isEmpty();
        assertThat(validator.validate(withPoint("-38.005544499999999987", "-5.75426E1").build())).isEmpty();
        assertThat(validator.validate(withPoint("1e-999999999", "1e-31").build()))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("latitude", "longitude");
        assertThat(validator.validate(withPoint("90.000001", "-180.5").countryCode("ARG").build()))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("latitude", "longitude", "countryCode");
        assertThat(validator.validate(legacy().street("a".repeat(256)).province("p".repeat(101)).countryCode("1A").build()))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("street", "province", "countryCode");
    }
}
