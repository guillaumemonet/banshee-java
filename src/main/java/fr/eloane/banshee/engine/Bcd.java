package fr.eloane.banshee.engine;

/** 8-digit packed BCD longs (scores), added and subtracted byte by byte with decimal carry; the last carry is lost. */
final class Bcd {

    private Bcd() {
    }

    /** The 6 low digits as a number (a digit above 9 reads as 9). */
    static int decimal6(int bcd) {
        int v = 0;
        for (int i = 5; i >= 0; i--) v = v * 10 + Math.min(9, (bcd >>> (4 * i)) & 15);
        return v;
    }

    static int add(int a, int b) {
        int r = 0, carry = 0;
        for (int i = 0; i < 4; i++) {
            int x = (a >>> (8 * i)) & 0xff, y = (b >>> (8 * i)) & 0xff;
            int lo = (x & 15) + (y & 15) + carry;
            int hiCarry = 0;
            if (lo > 9) {
                lo -= 10;
                hiCarry = 1;
            }
            int hi = (x >> 4) + (y >> 4) + hiCarry;
            carry = 0;
            if (hi > 9) {
                hi -= 10;
                carry = 1;
            }
            r |= ((hi << 4 | (lo & 15)) & 0xff) << (8 * i);
        }
        return r;
    }

    static int sub(int a, int b) {
        int r = 0, borrow = 0;
        for (int i = 0; i < 4; i++) {
            int x = (a >>> (8 * i)) & 0xff, y = (b >>> (8 * i)) & 0xff;
            int lo = (x & 15) - (y & 15) - borrow;
            int hiBorrow = 0;
            if (lo < 0) {
                lo += 10;
                hiBorrow = 1;
            }
            int hi = (x >> 4) - (y >> 4) - hiBorrow;
            borrow = 0;
            if (hi < 0) {
                hi += 10;
                borrow = 1;
            }
            r |= ((hi << 4 | (lo & 15)) & 0xff) << (8 * i);
        }
        return r;
    }
}
