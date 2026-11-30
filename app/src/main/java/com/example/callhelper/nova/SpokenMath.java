package com.example.callhelper.nova;

import java.util.ArrayList;
import java.util.List;

/** يحسب عبارات مثل «خمسة وعشرين ضرب أربعة» أو «100 قسمة 8 زائد 3». */
public final class SpokenMath {
    private SpokenMath() {}

    private static final class Op {
        final char op; final int next;
        Op(char op, int next) { this.op = op; this.next = next; }
    }

    private static Op readOp(String[] t, int i) {
        if (i >= t.length) return null;
        String w = t[i];
        boolean hasNext = i + 1 < t.length;
        switch (w) {
            case "زائد": case "زايد": case "جمع": case "زيد": case "زود": case "+": case "plus":
                return new Op('+', i + 1);
            case "ناقص": case "طرح": case "ينقص": case "minus":
                return new Op('-', i + 1);
            case "ضرب": case "مضروب": case "×": case "x": case "*": case "times":
                return new Op('*', hasNext && t[i + 1].equals("في") ? i + 2 : i + 1);
            case "في":
                return new Op('*', i + 1);
            case "قسمة": case "مقسوم": case "تقسيم": case "÷": case "/":
                return new Op('/', hasNext && t[i + 1].equals("علي") ? i + 2 : i + 1);
            case "علي":
                return new Op('/', i + 1);
            default:
                return null;
        }
    }

    /** null إذا لم تكن عبارة حسابية صالحة؛ NaN عند القسمة على صفر. */
    public static Double evaluate(String normalized) {
        if (normalized == null) return null;
        String[] t = normalized.trim().split("\\s+");
        List<Double> nums = new ArrayList<>();
        List<Character> ops = new ArrayList<>();
        ArabicNumbers.Num first = ArabicNumbers.readNumber(t, 0, true);
        if (first == null) return null;
        nums.add(first.value);
        int i = first.next;
        while (i < t.length) {
            Op op = readOp(t, i);
            if (op == null) return null;
            ArabicNumbers.Num r = ArabicNumbers.readNumber(t, op.next, true);
            if (r == null) return null;
            ops.add(op.op);
            nums.add(r.value);
            i = r.next;
        }
        if (ops.isEmpty()) return null;

        // أولوية الضرب والقسمة
        List<Double> vals = new ArrayList<>();
        List<Character> addOps = new ArrayList<>();
        double cur = nums.get(0);
        for (int k = 0; k < ops.size(); k++) {
            char o = ops.get(k);
            double nx = nums.get(k + 1);
            if (o == '*') cur *= nx;
            else if (o == '/') {
                if (nx == 0) return Double.NaN;
                cur /= nx;
            } else {
                vals.add(cur);
                addOps.add(o);
                cur = nx;
            }
        }
        vals.add(cur);
        double result = vals.get(0);
        for (int k = 0; k < addOps.size(); k++) {
            result = addOps.get(k) == '+' ? result + vals.get(k + 1) : result - vals.get(k + 1);
        }
        return result;
    }

    public static String format(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) return String.valueOf((long) Math.rint(v));
        String s = String.format(java.util.Locale.US, "%.4f", v);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }
}
