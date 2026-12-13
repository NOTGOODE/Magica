package com.notgoode.magica;

import java.util.ArrayList;
import java.util.List;

/** Сравнение нарисованных одной линией рун (упрощённый алгоритм $1, без поворота). */
public final class RuneMatcher {
    private static final int POINTS = 64;
    public static final double THRESHOLD = 0.16;

    /** Приводит линию к 64 точкам с центром в нуле и размером 1. Null, если штрих слишком короткий. */
    public static List<double[]> normalize(List<double[]> stroke) {
        double length = 0;
        for (int i = 1; i < stroke.size(); i++) length += distance(stroke.get(i - 1), stroke.get(i));
        if (length < 20) return null;

        List<double[]> result = new ArrayList<>();
        double step = length / (POINTS - 1);
        double travelled = 0;
        int segment = 1;
        for (int i = 0; i < POINTS; i++) {
            double wanted = i * step;
            while (segment < stroke.size() - 1
                    && travelled + distance(stroke.get(segment - 1), stroke.get(segment)) < wanted) {
                travelled += distance(stroke.get(segment - 1), stroke.get(segment));
                segment++;
            }
            double[] a = stroke.get(segment - 1);
            double[] b = stroke.get(segment);
            double d = distance(a, b);
            double t = d == 0 ? 0 : Math.max(0, Math.min(1, (wanted - travelled) / d));
            result.add(new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t});
        }

        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double sumX = 0, sumY = 0;
        for (double[] p : result) {
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
            sumX += p[0];
            sumY += p[1];
        }
        double size = Math.max(maxX - minX, maxY - minY);
        if (size == 0) return null;
        for (double[] p : result) {
            p[0] = (p[0] - sumX / POINTS) / size;
            p[1] = (p[1] - sumY / POINTS) / size;
        }
        return result;
    }

    /** Среднее расстояние между точками двух нормализованных рун: чем меньше, тем похожее. */
    public static double difference(List<double[]> a, List<double[]> b) {
        double sum = 0;
        for (int i = 0; i < POINTS; i++) sum += distance(a.get(i), b.get(i));
        return sum / POINTS;
    }

    private static double distance(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    private RuneMatcher() {}
}
