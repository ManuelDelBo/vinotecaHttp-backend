package com.utn.vinoteca.features.address.service;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.features.address.dto.AddressRequestDTO;
import com.utn.vinoteca.features.address.entity.AddressEntity;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reglas de una direccion: solo Argentina y con ubicacion confirmada, en el alta y en la edicion. */
class AddressLocationRulesTest {

    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 12, 3, 10, 0, 0, 123_456_789);
    private static final LocalDateTime LATER = FIRST.plusDays(1);

    /** Solo el domicilio escrito, sin pais ni punto. */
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

    private static void assertRejected(AddressEntity address, AddressRequestDTO dto, String message) {
        assertThatThrownBy(() -> AddressLocationRules.apply(address, dto, LATER))
                .isInstanceOf(BadRequestException.class).hasMessage(message);
    }

    // ------------------------------------------------------------- alta

    @Test
    void withoutCountryOrPointTheAddressIsRejected() {
        assertRejected(new AddressEntity(), legacy().build(), AddressLocationRules.ONLY_ARGENTINA);
        assertRejected(new AddressEntity(), legacy().countryCode("AR").build(), AddressLocationRules.LOCATION_REQUIRED);
        assertRejected(new AddressEntity(), withPoint("-38.0055", "-57.5426").build(), AddressLocationRules.ONLY_ARGENTINA);
    }

    @Test
    void otherCountriesAreRejected_withoutTouchingTheAddress() {
        for (String country : new String[]{"BO", "uy", " br "}) {
            AddressEntity address = located();

            assertRejected(address, withPoint("-38.0055", "-57.5426").countryCode(country).street("Otra").build(),
                    AddressLocationRules.ONLY_ARGENTINA);
            assertThat(address.getStreet()).isEqualTo("San Martín");
            assertThat(address.getCountryCode()).isEqualTo("AR");
        }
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
                legacy().latitude(new BigDecimal("-38")).locationConfirmed(true).build(),
                legacy().longitude(new BigDecimal("-57.6")).locationConfirmed(true).build(),
                legacy().latitude(new BigDecimal("-38")).longitude(new BigDecimal("-57.6")).build(),
                legacy().latitude(new BigDecimal("-38")).longitude(new BigDecimal("-57.6")).locationConfirmed(false).build(),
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
    void changingOnlyFloorOrApartmentKeepsThePoint() {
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
    void changingAnyPartOfTheLocationTextAsksForANewPoint() {
        AddressRequestDTO[] changes = {
                legacy().street("Belgrano").build(),
                legacy().streetNumber("1235").build(),
                legacy().city("Balcarce").build(),
                legacy().zipCode("7620").build(),
                legacy().province("Córdoba").build(),
                legacy().province("").build()
        };

        for (AddressRequestDTO change : changes) {
            assertRejected(located(), change, AddressLocationRules.LOCATION_REQUIRED);
        }

        AddressEntity address = located();
        AddressLocationRules.apply(address, withPoint("-38.1", "-57.6").street("Belgrano").build(), LATER);
        assertThat(address.getLatitude()).isEqualByComparingTo("-38.1");
    }

    @Test
    void thePointCannotBeRemovedNorTheCountryCleared() {
        assertRejected(located(), legacy().locationConfirmed(false).build(), AddressLocationRules.LOCATION_REQUIRED);
        assertRejected(located(), legacy().countryCode("").build(), AddressLocationRules.ONLY_ARGENTINA);
    }

    @Test
    void declaringArgentinaIsNotEnoughForAPointAbroad() {
        AddressEntity address = located();

        assertRejected(address, withPoint("-34.9011", "-56.1645").countryCode("AR").street("Otra").build(),
                AddressLocationRules.OUTSIDE_ARGENTINA);
        assertThat(address.getStreet()).isEqualTo("San Martín");

        address.setLatitude(new BigDecimal("-34.901100"));
        address.setLongitude(new BigDecimal("-56.164500"));
        assertThat(AddressLocationRules.isDeliverable(address)).isFalse();
    }

    @Test
    void onlyArgentineAddressesWithAConfirmedPointAreDeliverable() {
        assertThat(AddressLocationRules.isDeliverable(located())).isTrue();

        AddressEntity old = AddressEntity.builder().street("a").streetNumber("1").city("b").zipCode("c").build();
        assertThat(AddressLocationRules.isDeliverable(old)).isFalse();

        AddressEntity abroad = located();
        abroad.setCountryCode("BO");
        assertThat(AddressLocationRules.isDeliverable(abroad)).isFalse();

        AddressEntity unconfirmed = located();
        unconfirmed.setLocationConfirmedAt(null);
        assertThat(AddressLocationRules.isDeliverable(unconfirmed)).isFalse();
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
