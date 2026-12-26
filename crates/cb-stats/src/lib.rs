//! Benchmark statistics shared by the CodeBench Lab core.
//!
//! All values are in nanoseconds unless stated otherwise.
//! Percentiles use linear interpolation between order statistics.
//! Outlier trimming uses Tukey fences: `[Q1 - 1.5*IQR, Q3 + 1.5*IQR]`.

/// Aggregated statistics for one sample set.
#[derive(Debug, Clone, PartialEq)]
pub struct Summary {
    /// Number of samples.
    pub n: usize,
    /// Smallest sample.
    pub min: f64,
    /// Largest sample.
    pub max: f64,
    /// Arithmetic mean.
    pub mean: f64,
    /// 50th percentile.
    pub median: f64,
    /// Population standard deviation (divide by N).
    pub stddev: f64,
    /// 95th percentile.
    pub p95: f64,
    /// 99th percentile.
    pub p99: f64,
    /// Mean after removing Tukey-fence outliers.
    pub trimmed_mean: f64,
    /// Number of samples removed by Tukey fences.
    pub outliers_removed: usize,
}

/// Percentile of an already sorted slice using linear interpolation.
fn percentile_sorted(sorted: &[f64], p: f64) -> f64 {
    if sorted.is_empty() {
        return f64::NAN;
    }
    if sorted.len() == 1 {
        return sorted[0];
    }
    let rank = (p / 100.0) * (sorted.len() - 1) as f64;
    let lo = rank.floor() as usize;
    let hi = rank.ceil() as usize;
    let frac = rank - lo as f64;
    sorted[lo] + (sorted[hi] - sorted[lo]) * frac
}

/// Computes a [`Summary`] for `samples`.
///
/// Returns `None` if the sample set is empty or contains non-finite values.
pub fn summary(samples: &[f64]) -> Option<Summary> {
    if samples.is_empty() || samples.iter().any(|v| !v.is_finite()) {
        return None;
    }
    let mut sorted = samples.to_vec();
    sorted.sort_by(|a, b| a.partial_cmp(b).expect("finite values are comparable"));
    let n = sorted.len();
    let min = sorted[0];
    let max = sorted[n - 1];
    let mean = sorted.iter().sum::<f64>() / n as f64;
    let var = sorted.iter().map(|v| (v - mean) * (v - mean)).sum::<f64>() / n as f64;
    let stddev = var.sqrt();
    let median = percentile_sorted(&sorted, 50.0);
    let p95 = percentile_sorted(&sorted, 95.0);
    let p99 = percentile_sorted(&sorted, 99.0);
    let q1 = percentile_sorted(&sorted, 25.0);
    let q3 = percentile_sorted(&sorted, 75.0);
    let iqr = q3 - q1;
    let lo = q1 - 1.5 * iqr;
    let hi = q3 + 1.5 * iqr;
    let kept: Vec<f64> = sorted
        .iter()
        .copied()
        .filter(|&v| v >= lo && v <= hi)
        .collect();
    let outliers_removed = n - kept.len();
    let trimmed_mean = if kept.is_empty() {
        mean
    } else {
        kept.iter().sum::<f64>() / kept.len() as f64
    };
    Some(Summary {
        n,
        min,
        max,
        mean,
        median,
        stddev,
        p95,
        p99,
        trimmed_mean,
        outliers_removed,
    })
}

impl Summary {
    /// Serializes the summary to a compact JSON object.
    pub fn to_json(&self) -> String {
        format!(
            "{{\"n\":{},\"min\":{:.3},\"max\":{:.3},\"mean\":{:.3},\"median\":{:.3},\"stddev\":{:.3},\"p95\":{:.3},\"p99\":{:.3},\"trimmed_mean\":{:.3},\"outliers_removed\":{}}}",
            self.n,
            self.min,
            self.max,
            self.mean,
            self.median,
            self.stddev,
            self.p95,
            self.p99,
            self.trimmed_mean,
            self.outliers_removed
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_is_none() {
        assert!(summary(&[]).is_none());
    }

    #[test]
    fn nan_is_none() {
        assert!(summary(&[1.0, f64::NAN]).is_none());
        assert!(summary(&[f64::INFINITY]).is_none());
    }

    #[test]
    fn single_sample() {
        let s = summary(&[42.0]).unwrap();
        assert_eq!(s.n, 1);
        assert_eq!(s.min, 42.0);
        assert_eq!(s.max, 42.0);
        assert_eq!(s.median, 42.0);
        assert_eq!(s.stddev, 0.0);
        assert_eq!(s.outliers_removed, 0);
    }

    #[test]
    fn known_values() {
        let s = summary(&[10.0, 20.0, 30.0, 40.0]).unwrap();
        assert_eq!(s.mean, 25.0);
        assert_eq!(s.median, 25.0);
        assert_eq!(s.min, 10.0);
        assert_eq!(s.max, 40.0);
        // population variance = ((15^2 + 5^2 + 5^2 + 15^2)/4) = 125
        assert!((s.stddev - 125f64.sqrt()).abs() < 1e-9);
        assert_eq!(s.outliers_removed, 0);
    }

    #[test]
    fn percentile_interpolates() {
        let sorted = [1.0, 2.0, 3.0, 4.0, 5.0];
        assert!((percentile_sorted(&sorted, 50.0) - 3.0).abs() < 1e-12);
        // rank = 0.95 * 4 = 3.8 -> 4 + (5-4)*0.8 = 4.8
        assert!((percentile_sorted(&sorted, 95.0) - 4.8).abs() < 1e-12);
    }

    #[test]
    fn tukey_outlier_removed() {
        // 100 samples around 1000 ns + one spike
        let mut v: Vec<f64> = (0..100).map(|i| 1000.0 + (i % 5) as f64).collect();
        v.push(1_000_000.0);
        let s = summary(&v).unwrap();
        assert_eq!(s.outliers_removed, 1);
        assert!(s.trimmed_mean < 1100.0);
        assert_eq!(s.max, 1_000_000.0);
    }

    #[test]
    fn json_is_compact() {
        let s = summary(&[1.0, 2.0, 3.0]).unwrap();
        let j = s.to_json();
        assert!(j.starts_with('{') && j.ends_with('}'));
        assert!(j.contains("\"n\":3"));
    }

    #[test]
    fn unsorted_input_same_result() {
        let a = summary(&[3.0, 1.0, 2.0]).unwrap();
        let b = summary(&[2.0, 3.0, 1.0]).unwrap();
        assert_eq!(a, b);
    }
}
