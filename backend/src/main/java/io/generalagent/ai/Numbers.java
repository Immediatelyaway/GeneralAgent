package io.generalagent.ai;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;
import static io.generalagent.ai.ChatTool.InputError;

/** Bounded decimal arithmetic. No eval, scripts, variables or access to JVM functions. */
final class Numbers {
    private static final MathContext MC=MathContext.DECIMAL128;
    private static final String DECIMAL="[-+]?(?:[0-9]{1,80}(?:[.][0-9]{0,80})?|[.][0-9]{1,80})";

    private static BigDecimal decimal(String raw) {
        if (!raw.matches(DECIMAL)) throw new InputError("请输入十进制数字，每部分最多 80 位。");
        return new BigDecimal(raw,MC);
    }

    private static String display(BigDecimal n) {
        var result=n.stripTrailingZeros();
        return Math.abs(result.scale())>150 ? result.toString() : result.toPlainString();
    }

    private final String text;
    private int pos;
    private Numbers(String text) { this.text=text.replace('×','*').replace('÷','/'); }

    static String calc(String expression) {
        if (expression.length()>1000) throw new InputError("算式最多 1000 字符。");
        var parser=new Numbers(expression);
        var value=parser.sum(0);
        if (parser.pos!=expression.length()) throw new InputError("请检查运算符和括号。");
        return display(value);
    }

    private boolean take(char token) {
        while (pos<text.length() && Character.isWhitespace(text.charAt(pos))) pos++;
        if (pos==text.length() || text.charAt(pos)!=token) return false;
        pos++;
        return true;
    }

    private BigDecimal sum(int depth) {
        var n=product(depth);
        while (true) {
            if (take('+')) n=n.add(product(depth),MC);
            else if (take('-')) n=n.subtract(product(depth),MC);
            else return n;
        }
    }

    private BigDecimal product(int depth) {
        var n=factor(depth);
        while (true) {
            if (take('*')) n=n.multiply(factor(depth),MC);
            else if (take('/')) {
                var divisor=factor(depth);
                if (divisor.signum()==0) throw new InputError("除数不能为零。");
                n=n.divide(divisor,MC);
            } else return n;
        }
    }

    private BigDecimal factor(int depth) {
        if (depth>32) throw new InputError("算式嵌套过深。");
        boolean minus=take('-');
        BigDecimal n;
        if (take('(')) {
            n=sum(depth+1);
            if (!take(')')) throw new InputError("缺少右括号。");
        } else {
            int start=pos;
            while (pos<text.length() && "0123456789.".indexOf(text.charAt(pos))>=0) pos++;
            n=decimal(text.substring(start,pos));
        }
        if (take('%')) n=n.movePointLeft(2);
        return minus ? n.negate() : n;
    }

    static String stats(String raw) {
        var values=Arrays.stream(raw.split("[,，;；\\s]+")).map(Numbers::decimal).sorted().toList();
        int size=values.size();
        if (size==0) throw new InputError("请提供至少一个数字。");
        var sum=values.stream().reduce(BigDecimal.ZERO,BigDecimal::add);
        var median=values.get((size-1)/2).add(values.get(size/2)).divide(BigDecimal.valueOf(2),MC);
        return "数量 "+size+"\n合计 "+display(sum)+"\n平均值 "+display(sum.divide(BigDecimal.valueOf(size),MC))
                +"\n中位数 "+display(median)+"\n最小值 "+display(values.getFirst())+"\n最大值 "+display(values.getLast());
    }

    private static final List<Map<String,String>> UNITS=List.of(
        Map.of("mm","0.001","cm","0.01","m","1","km","1000","in","0.0254","ft","0.3048","mi","1609.344"),
        Map.of("mg","0.001","g","1","kg","1000","lb","453.59237","oz","28.349523125"),
        Map.of("ms","0.001","s","1","min","60","h","3600","d","86400"),
        Map.of("B","1","KB","1000","MB","1000000","GB","1000000000","KiB","1024","MiB","1048576","GiB","1073741824"));
    static String convert(String raw) {
        var a=raw.split("\\s+");
        if (a.length==3) for (var units:UNITS) {
            if (units.containsKey(a[1]) && units.containsKey(a[2])) {
                return display(decimal(a[0]).multiply(decimal(units.get(a[1]))).divide(decimal(units.get(a[2])),MC))+" "+a[2];
            }
        }
        throw new InputError("格式：数值 原单位 目标单位。支持同类换算 "+UNITS.stream().map(Map::keySet).toList());
    }
}
