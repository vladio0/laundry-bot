package com.vladio.laundry.payment;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCodeTest {

    @Test
    void findsCodeInsideFreeText() {
        assertThat(PaymentService.extractCode("Стірка lk7m2p дякую")).contains("LK7M2P");
        assertThat(PaymentService.extractCode("код: LABCDE")).contains("LABCDE");
    }

    @Test
    void ignoresWordsThatOnlyLookLikeCodes() {
        assertThat(PaymentService.extractCode("LAUNDRY 706")).isEmpty();
        assertThat(PaymentService.extractCode("")).isEmpty();
        assertThat(PaymentService.extractCode("LO1IL0")).isEmpty(); // confusable characters are never issued
    }

    @RepeatedTest(50)
    void everyGeneratedCodeIsRecognised() throws Exception {
        Method gen = com.vladio.laundry.service.BookingService.class.getDeclaredMethod("newPaymentCode");
        gen.setAccessible(true);
        String code = (String) gen.invoke(null);
        assertThat(PaymentService.extractCode("Оплата " + code.toLowerCase() + "!")).contains(code);
    }
}
