package com.spaceindustry.core.thermal;

/**
 * Gaussian elimination with partial pivoting for small dense SPD/diagonally dominant thermal matrices.
 */
public final class LinearSolver {
    private LinearSolver() {
    }

    public static double[] solve(double[][] matrix, double[] rhs) {
        int n = rhs.length;
        if (n == 0) {
            return new double[0];
        }
        double[][] a = new double[n][n];
        double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(matrix[i], 0, a[i], 0, n);
            b[i] = rhs[i];
        }

        for (int col = 0; col < n; col++) {
            int pivot = col;
            double maxAbs = Math.abs(a[col][col]);
            for (int row = col + 1; row < n; row++) {
                double candidate = Math.abs(a[row][col]);
                if (candidate > maxAbs) {
                    maxAbs = candidate;
                    pivot = row;
                }
            }
            if (maxAbs < 1e-15) {
                throw new IllegalStateException("Singular thermal matrix at column " + col);
            }
            if (pivot != col) {
                double[] tmpRow = a[col];
                a[col] = a[pivot];
                a[pivot] = tmpRow;
                double tmpVal = b[col];
                b[col] = b[pivot];
                b[pivot] = tmpVal;
            }
            double diag = a[col][col];
            for (int row = col + 1; row < n; row++) {
                double factor = a[row][col] / diag;
                if (factor == 0.0) {
                    continue;
                }
                a[row][col] = 0.0;
                for (int k = col + 1; k < n; k++) {
                    a[row][k] -= factor * a[col][k];
                }
                b[row] -= factor * b[col];
            }
        }

        double[] x = new double[n];
        for (int i = n - 1; i >= 0; i--) {
            double sum = b[i];
            for (int k = i + 1; k < n; k++) {
                sum -= a[i][k] * x[k];
            }
            x[i] = sum / a[i][i];
        }
        return x;
    }
}
