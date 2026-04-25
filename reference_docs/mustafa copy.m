%%%          Nazarbayev University              %%%
%%% Laboratory of Biosensors and Bioinstruments %%%
%%%        Author: Bissen Aidana                %%%

clear; close all; clc;

%% === Choose which color channel to analyze ===
channel_set = 'b';   % 'r', 'g', or 'b'

%% === EXPERIMENT TIMING ===
photos_per_min = 18;           % 3 photos every 10 s
dt_min = 1 / photos_per_min;   % minutes per photo

%% === Define concentration labels ===
concentrations = {'Artificial Saliva', '100 aM', '100 fM', '100 pM', '100 nM'};

% blank + actual concentration values in molar
conc_M = [NaN, 1e-16, 1e-13, 1e-10, 1e-7];

% log10 concentration for regression (exclude blank)
logC = log10(conc_M(2:end));
conc_prefixes = {'concentration0', 'concentration1', 'concentration2', 'concentration3', 'concentration4'};

mat_files = cell(1, numel(conc_prefixes));
for i = 1:numel(conc_prefixes)
    mat_files{i} = sprintf('%s_%s.mat', conc_prefixes{i}, channel_set);
end

colors = {[0 0 0], [0 0.4 1], [1 0.2 0.2], [0.2 0.8 0.2], [0.7 0.3 1]};

%% === Storage variables ===
nConc = numel(mat_files);

segment_times        = cell(1, nConc);
segment_intensities  = cell(1, nConc);   % cleaned original
segment_flattened    = cell(1, nConc);   % flattened with ripple
segment_percent      = cell(1, nConc);   % normalized flattened
segment_percent_orig = cell(1, nConc);   % normalized original

avg_intensities = zeros(1, nConc);
avg_flattened   = zeros(1, nConc);
avg_percent     = zeros(1, nConc);

std_original         = zeros(1, nConc);
sem_original         = zeros(1, nConc);
std_percent_original = zeros(1, nConc);
sem_percent_original = zeros(1, nConc);

dominant_modes_all = cell(1, nConc);

time_offset = 0;
all_time = [];
all_intensity = [];

%% === Parameters for flattening ===
num_modes_to_keep = 5;   % top 5 modes
round_digits      = 2;
alpha             = 0.90; % smaller = more ripple preserved
smooth_window     = 3;

%% ========================================================================
%% === PROCESS EACH CONCENTRATION SEGMENT
%% ========================================================================
for i = 1:nConc

    data = load(mat_files{i});   % expects: time_points, intensity_values

    % Convert photo index to time in minutes
    time_points = (data.time_points - 1) * dt_min + time_offset;
    y = double(data.intensity_values(:));

    %% === Remove first 100 points BEFORE resampling ===
    removeN = 100;
    if length(y) > removeN
        y = y(removeN+1:end);
        time_points = time_points(removeN+1:end);
    end

    %% === CLEANING / RESAMPLING PIPELINE ===
    y = medfilt1(y, 5);              % remove spikes
    y_smooth = sgolayfilt(y, 3, 11); % smooth

    % pad
    padN = 50;
    y_pad = [repmat(y_smooth(1), padN, 1); ...
             y_smooth; ...
             repmat(y_smooth(end), padN, 1)];

    % downsample
    y_down = y_pad(1:3:end);

    % interpolate
    x_down = linspace(1, length(y_pad), length(y_down));
    x_full = 1:length(y_pad);
    y_resampled = interp1(x_down, y_down, x_full, 'pchip')';

    % remove padding
    y_resampled = y_resampled(padN+1:end-padN);

    % final smoothing
    y_resampled = sgolayfilt(y_resampled, 3, 9);

    %% === Trim first & last 6 points ===
    trimN = 6;
    if length(y_resampled) > 2*trimN
        y_resampled = y_resampled(trimN+1:end-trimN);
        time_points = time_points(trimN+1:end-trimN);
    end

    intensity_values = y_resampled(:);

    %% === MODE-BASED FLATTENING ===
    rounded_vals = round(intensity_values, round_digits);

    [unique_vals, ~, idx_map] = unique(rounded_vals);
    counts = accumarray(idx_map, 1);

    [~, sort_idx] = sort(counts, 'descend');
    top_idx = sort_idx(1:min(num_modes_to_keep, numel(sort_idx)));
    dominant_modes = sort(unique_vals(top_idx));
    dominant_modes_all{i} = dominant_modes;

    mode_signal = zeros(size(intensity_values));
    for k = 1:length(intensity_values)
        [~, nearest_idx] = min(abs(intensity_values(k) - dominant_modes));
        mode_signal(k) = dominant_modes(nearest_idx);
    end

    flattened_signal = alpha * mode_signal + (1 - alpha) * intensity_values;
    flattened_signal = movmean(flattened_signal, smooth_window);

    %% === Store ===
    segment_times{i}       = time_points;
    segment_intensities{i} = intensity_values;
    segment_flattened{i}   = flattened_signal;

    avg_intensities(i) = mean(intensity_values);
    avg_flattened(i)   = mean(flattened_signal);

    std_original(i) = std(intensity_values);
    sem_original(i) = std(intensity_values) / sqrt(length(intensity_values));

    all_time = [all_time, time_points];
    all_intensity = [all_intensity; intensity_values];

    % update offset
    time_offset = time_points(end);
end

%% ========================================================================
%% === NORMALIZATION RELATIVE TO concentration0
%% Response_conc = (conc_i - conc_0) / conc_0 * 100
%% ========================================================================
conc0_mean = mean(segment_flattened{1});

for i = 1:nConc
    segment_percent{i} = ((conc0_mean - segment_flattened{i}) / conc0_mean) * 100;
    avg_percent(i) = mean(segment_percent{i});

    segment_percent_orig{i} = ((conc0_mean - segment_intensities{i}) / conc0_mean) * 100;

    std_percent_original(i) = std(segment_percent_orig{i});
    sem_percent_original(i) = std(segment_percent_orig{i}) / ...
        sqrt(length(segment_percent_orig{i}));
end

% force blank average exactly to 0 for cleaner presentation
avg_percent(1) = 0;

%% ========================================================================
%% === LINEAR FIT FOR NORMALIZED RESPONSE
%% ========================================================================
p_conc = polyfit(conc_M, avg_percent, 1);
fit_vals = polyval(p_conc, conc_M);
sensitivity_percent = p_conc(1);

%% ========================================================================
%% === PAPER-STYLE LOD CALCULATION (Chiavaioli-style from article)
%% xLoD = f^(-1)( y_blank + 3*sigma_max )
%% regression is done versus log10(concentration)
%% ========================================================================

% --- blank response ---
y_blank = mean(segment_percent_orig{1});

% --- standard deviation at each condition (repeated measurements) ---
std_each = zeros(1, nConc);
for i = 1:nConc
    std_each(i) = std(segment_percent_orig{i});
end

% maximum standard deviation across all tested conditions
sigma_max = max(std_each);

% threshold used for LOD
y_threshold = y_blank + 3 * sigma_max;

% --- response means for non-blank concentrations only ---
y_fitdata = avg_percent(2:end);

% --- choose regression order ---
% Paper shows log-linear in PBS and log-quadratic in artificial urine figure.
% For your sparse dataset, quadratic can still be used if you want to mimic Fig. 3(a).
fit_order = 2;   % use 1 for log-linear, 2 for log-quadratic

p_lod = polyfit(logC, y_fitdata, fit_order);

% fitted curve for plotting
logC_fine = linspace(min(logC), max(logC), 400);
y_fit_fine = polyval(p_lod, logC_fine);

% --- inverse regression to get log10(LOD) ---
if fit_order == 1
    % y = p1*x + p2
    if abs(p_lod(1)) > eps
        logLOD = (y_threshold - p_lod(2)) / p_lod(1);
    else
        logLOD = NaN;
    end
else
    % y = a*x^2 + b*x + c
    % solve a*x^2 + b*x + c = y_threshold
    roots_lod = roots([p_lod(1), p_lod(2), p_lod(3) - y_threshold]);

    % keep only real roots
    roots_lod = roots_lod(abs(imag(roots_lod)) < 1e-9);
    roots_lod = real(roots_lod);

    % choose the root inside (or closest to) fitted concentration range
    if isempty(roots_lod)
        logLOD = NaN;
    else
        in_range = roots_lod(roots_lod >= min(logC) & roots_lod <= max(logC));
        if ~isempty(in_range)
            logLOD = min(in_range);   % earliest detectable concentration
        else
            [~, idxMin] = min(abs(roots_lod - min(logC)));
            logLOD = roots_lod(idxMin);
        end
    end
end

% convert back to molar concentration
LOD_M = 10^(logLOD);

% optional: convert to a readable unit
if isnan(LOD_M)
    LOD_text = 'NaN';
elseif LOD_M < 1e-15
    LOD_text = sprintf('%.3g aM', LOD_M * 1e18);
elseif LOD_M < 1e-12
    LOD_text = sprintf('%.3g fM', LOD_M * 1e15);
elseif LOD_M < 1e-9
    LOD_text = sprintf('%.3g pM', LOD_M * 1e12);
elseif LOD_M < 1e-6
    LOD_text = sprintf('%.3g nM', LOD_M * 1e9);
else
    LOD_text = sprintf('%.3g M', LOD_M);
end

% R^2 on fitted non-blank points
y_pred = polyval(p_lod, logC);
SS_res = sum((y_fitdata - y_pred).^2);
SS_tot = sum((y_fitdata - mean(y_fitdata)).^2);
R2_lod = 1 - SS_res / SS_tot;


%% ========================================================================
%% === Plot 1: Cleaned Original Intensity vs Time
%% ========================================================================
figure('Color','w'); hold on;

line_handles = gobjects(1, nConc);
for i = 1:nConc
    line_handles(i) = plot(segment_times{i}, segment_intensities{i}, ...
        'Color', colors{i}, 'LineWidth', 1.5);

    x_avg = mean(segment_times{i});
    y_avg = mean(segment_intensities{i});

    plot(x_avg, y_avg, 'o', ...
        'MarkerSize', 8, ...
        'MarkerFaceColor', colors{i}, ...
        'MarkerEdgeColor', 'k', ...
        'LineWidth', 1.0, ...
        'HandleVisibility', 'off');
end

xlabel('Time (min)');
ylabel('Intensity (pixels)');
title(sprintf('Cleaned Intensity vs Time — %s channel', upper(channel_set)));
legend(line_handles, concentrations, 'Location', 'best');
grid on;
box on;
hold off;

%% ========================================================================
%% === Plot 2: Flattened Intensity vs Time
%% ========================================================================
figure('Color','w'); hold on;

line_handles = gobjects(1, nConc);
for i = 1:nConc
    line_handles(i) = plot(segment_times{i}, segment_flattened{i}, ...
        'Color', colors{i}, 'LineWidth', 1.5);

    x_avg = mean(segment_times{i});
    y_avg = mean(segment_flattened{i});

    plot(x_avg, y_avg, 'o', ...
        'MarkerSize', 8, ...
        'MarkerFaceColor', colors{i}, ...
        'MarkerEdgeColor', 'k', ...
        'LineWidth', 1.0, ...
        'HandleVisibility', 'off');
end

xlabel('Time (min)');
ylabel('Intensity (pixels)');
title(sprintf('Flattened Intensity vs Time (Top %d Modes) — %s channel', ...
    num_modes_to_keep, upper(channel_set)));
legend(line_handles, concentrations, 'Location', 'best');
grid on;
box on;
hold off;

%% ========================================================================
%% === SUMMARY
%% ========================================================================
fprintf('------------------------------------------------------\n');
fprintf('Paper-style LOD method: xLoD = f^(-1)(y_blank + 3*sigma_max)\n');
fprintf('y_blank                       : %.6f %%\n', y_blank);
fprintf('sigma_max                     : %.6f %%\n', sigma_max);
fprintf('threshold                     : %.6f %%\n', y_threshold);
fprintf('log10(LOD [M])                : %.6f\n', logLOD);
fprintf('LOD                           : %s\n', LOD_text);
fprintf('R^2 of regression             : %.6f\n', R2_lod);
 
fprintf('\n=== SUMMARY (%s channel) ===\n', upper(channel_set));
for i = 1:nConc
    fprintf('%-18s -> Mean(raw) = %10.2f | Mean(flat) = %10.2f | Response = %8.3f %%\n', ...
        concentrations{i}, avg_intensities(i), avg_flattened(i), avg_percent(i));

    fprintf('   Dominant modes: ');
    fprintf('%.4f ', dominant_modes_all{i});
    fprintf('\n');
end

fprintf('------------------------------------------------------\n');
fprintf('Sensitivity (normalized)      : %.4f %%/step\n', sensitivity_percent);
fprintf('Threshold (blank + 3sigma)    : %.4f %%\n', y_threshold);


%% ========================================================================
%% === Helper function
%% ========================================================================
function img = read_conc_image(baseName)
    exts = {'.jpg', '.jpeg', '.png', '.tif', '.tiff', '.bmp'};

    for k = 1:numel(exts)
        fname = [baseName exts{k}];
        if exist(fname, 'file')
            img = imread(fname);
            return;
        end
    end

    error('Image file for %s not found. Expected e.g. %s.jpg', baseName, baseName);
end