%%%          Nazarbayev University              %%%
%%% Laboratory of Biosensors and Bioinstruments %%%
%%%        Author: Bissen Aidana                %%%

clear; close all; clc;

%% === Choose which color channel to analyze ===
channel_set = 'r';   % 'r', 'g', or 'b'

%% === Define .mat file names and RI values ===
RI_prefixes = {'RI1', 'RI2', 'RI3', 'RI4', 'RI5', 'RI6'};
RI_values   = [1.3478, 1.3509, 1.3541, 1.3573, 1.3606, 1.3648];
mat_files = cell(1, numel(RI_prefixes));
for i = 1:numel(RI_prefixes)
    mat_files{i} = sprintf('%s_%s.mat', RI_prefixes{i}, channel_set);
end

colors = {[0 0 1], [1 0 0], [0 0.6 0], [0 0.1 0.3], ...
          [0 1 0], [1 0 0.5], [0 1 1], [1 0 1]};

%% === Storage variables ===
segment_times        = cell(1, numel(mat_files));
segment_intensities  = cell(1, numel(mat_files));   % original filtered
segment_flattened    = cell(1, numel(mat_files));   % flattened with ripple
segment_percent      = cell(1, numel(mat_files));   % flattened normalized
segment_percent_orig = cell(1, numel(mat_files));   % original normalized

avg_intensities  = zeros(1, numel(mat_files));
avg_flattened    = zeros(1, numel(mat_files));
avg_percent      = zeros(1, numel(mat_files));

std_original          = zeros(1, numel(mat_files));
sem_original          = zeros(1, numel(mat_files));
std_percent_original  = zeros(1, numel(mat_files));
sem_percent_original  = zeros(1, numel(mat_files));

dominant_modes_all = cell(1, numel(mat_files));

time_offset = 0;
all_intensity = [];

%% === Parameters for flattening ===
num_modes_to_keep = 3;   % number of dominant modes
round_digits      = 2;   % rounding before mode analysis
alpha             = 0.5; % smaller = more ripple preserved
smooth_window     = 3;   % moving average after blending
photos_per_min = 18;           % 3 photos every 10 s
dt_min = 1 / photos_per_min;   % minutes per photo

%% === Load and process each RI ===
for i = 1:numel(mat_files)

    data = load(mat_files{i});   % expects: intensity_values, time_points
    time_points = (data.time_points - 1) * dt_min + time_offset;
    intensity_values = double(data.intensity_values(:));

    %% === LOW-PASS FILTER ===
    fs = 1;
    cutoff = 0.05;
    [b, a] = butter(4, cutoff/(fs/2), 'low');
    intensity_values = filtfilt(b, a, intensity_values);

    %% === STEP 1: ROUND VALUES FOR MODE ANALYSIS ===
    rounded_vals = round(intensity_values, round_digits);

    %% === STEP 2: FIND UNIQUE VALUES AND COUNTS ===
    [unique_vals, ~, idx_map] = unique(rounded_vals);
    counts = accumarray(idx_map, 1);

    %% === STEP 3: TAKE TOP N DOMINANT MODES ===
    [~, sort_idx] = sort(counts, 'descend');
    top_idx = sort_idx(1:min(num_modes_to_keep, numel(sort_idx)));
    dominant_modes = sort(unique_vals(top_idx));
    dominant_modes_all{i} = dominant_modes;

    %% === STEP 4: ASSIGN EACH POINT TO NEAREST DOMINANT MODE ===
    mode_signal = zeros(size(intensity_values));
    for k = 1:length(intensity_values)
        [~, nearest_idx] = min(abs(intensity_values(k) - dominant_modes));
        mode_signal(k) = dominant_modes(nearest_idx);
    end

    %% === STEP 5: BLEND FLAT SIGNAL WITH ORIGINAL TO KEEP SMALL RIPPLES ===
    flattened_signal = alpha * mode_signal + (1 - alpha) * intensity_values;

    %% === STEP 6: LIGHT SMOOTHING ===
    flattened_signal = movmean(flattened_signal, smooth_window);

    %% === Store results ===
    segment_times{i}       = time_points;
    segment_intensities{i} = intensity_values;
    segment_flattened{i}   = flattened_signal;

    avg_intensities(i) = mean(intensity_values);
    avg_flattened(i)   = mean(flattened_signal);

    % Error bars based on ORIGINAL filtered values
    std_original(i) = std(intensity_values);
    sem_original(i) = std(intensity_values) / sqrt(length(intensity_values));

    % Keep original values for global normalization
    all_intensity = [all_intensity; intensity_values(:)];

    time_offset = time_points(end);
end

%% === LOAD AIR REFERENCE ===
air_file = sprintf('air_%s.mat', channel_set);
air_data = load(air_file);

air_signal = double(air_data.intensity_values(:));

% apply SAME filtering as RI signals
fs = 1;
cutoff = 0.05;
[b, a] = butter(4, cutoff/(fs/2), 'low');
air_signal = filtfilt(b, a, air_signal);

% mean air response
air_mean = mean(air_signal);

%% === PERCENT NORMALIZATION ===
% Use original filtered full data range for normalization
%% === AIR-BASED NORMALIZATION ===

for i = 1:numel(mat_files)

    % flattened response (relative to air)
    segment_percent{i} = ((segment_flattened{i} - air_mean)/air_mean) * 100;

    avg_percent(i) = mean(segment_percent{i});

    % error bars from ORIGINAL signal relative to air
    segment_percent_orig{i} = ((segment_intensities{i} - air_mean)/air_mean) * 100;

    std_percent_original(i) = std(segment_percent_orig{i});
    sem_percent_original(i) = std(segment_percent_orig{i}) / ...
        sqrt(length(segment_percent_orig{i}));
end
%% === LINEAR FIT IN PERCENTAGE ===
p = polyfit(RI_values, avg_percent, 1);
fit_vals = polyval(p, RI_values);

sensitivity_percent = p(1);

SS_res = sum((avg_percent - fit_vals).^2);
SS_tot = sum((avg_percent - mean(avg_percent)).^2);
R2 = 1 - SS_res / SS_tot;

fprintf('Sensitivity (%s channel): %.4f %%/RIU\n', ...
        upper(channel_set), sensitivity_percent);
fprintf('R^2 (%s channel): %.4f\n', upper(channel_set), R2);

%% === COMBINED FIGURE: Flattened Intensity + Average Markers + Long Arrows + RGB Images ===
figure('Color','w', 'Position', [50 50 1500 950]);

% -----------------------------
% Adjustable layout parameters
% -----------------------------
plot_pos   = [0.08 0.51 0.88 0.45];   % [left bottom width height]
img_h      = 0.12;                   % height of each image
img_w      = 0.2;                   % width of each image
gap_y      = 0.012;                   % vertical gap between image rows
arrow_gap  = 0.008;                   % gap below circle before arrow starts
arrow_end_y = 0.43;                   % where arrows should end (top of image block)
row_label_x = 0.915;                   % x-position for R/G/B labels

% -----------------------------
% Main axis (top plot)
% -----------------------------
ax = axes('Position', plot_pos);
hold(ax, 'on');

line_handles = gobjects(1, numel(mat_files));
x_avg_all = zeros(1, numel(mat_files));
y_avg_all = zeros(1, numel(mat_files));

for i = 1:numel(mat_files)
    % flattened line
    line_handles(i) = plot(ax, segment_times{i}, segment_flattened{i}, ...
        'Color', colors{i}, 'LineWidth', 1.2);

    % average marker
    x_avg_all(i) = mean(segment_times{i});
    y_avg_all(i) = mean(segment_flattened{i});

    plot(ax, x_avg_all(i), y_avg_all(i), 'o', ...
        'MarkerSize', 9, ...
        'MarkerFaceColor', colors{i}, ...
        'MarkerEdgeColor', 'k', ...
        'LineWidth', 1.0, ...
        'HandleVisibility', 'off');
end

xlabel(ax, 'Time (minutes)');
hx = get(ax, 'XLabel');
set(hx, 'Units', 'normalized');
set(hx, 'HorizontalAlignment', 'right');
set(hx, 'Position', [1.0 -0.08 0]);
ylabel(ax, 'Intensity (pixels)');
title(ax, 'Intensity vs Time');

legend(ax, line_handles, ...
    arrayfun(@(x) sprintf('RI = %.4f', x), RI_values, 'UniformOutput', false), ...
    'Location', 'best');

grid(ax, 'on');
box(ax, 'on');

drawnow;

% -----------------------------
% Convert average points to normalized figure coordinates
% -----------------------------
x_lim = xlim(ax);
y_lim = ylim(ax);
ax_pos = ax.Position;

x_norm_all = zeros(1, numel(mat_files));
y_norm_all = zeros(1, numel(mat_files));

for i = 1:numel(mat_files)
    x_norm_all(i) = ax_pos(1) + ...
        (x_avg_all(i) - x_lim(1)) / (x_lim(2) - x_lim(1)) * ax_pos(3);

    y_norm_all(i) = ax_pos(2) + ...
        (y_avg_all(i) - y_lim(1)) / (y_lim(2) - y_lim(1)) * ax_pos(4);
end

% -----------------------------
% Draw long arrows directly below each circle
% -----------------------------
for i = 1:numel(mat_files)
    annotation('arrow', ...
        [x_norm_all(i) x_norm_all(i)], ...
        [y_norm_all(i) - arrow_gap  arrow_end_y], ...
        'Color', 'k', ...
        'LineWidth', 1.0);
end

% -----------------------------
% Row labels on the left
% -----------------------------
annotation('textbox', [row_label_x 0.305 0.035 0.03], ...
    'String', 'Red', ...
    'EdgeColor', 'none', ...
    'HorizontalAlignment', 'center', ...
    'FontWeight', 'bold', ...
    'FontSize', 12, ...
    'Color', [0.8 0 0]);

annotation('textbox', [row_label_x 0.198 0.035 0.03], ...
    'String', 'Green', ...
    'EdgeColor', 'none', ...
    'HorizontalAlignment', 'center', ...
    'FontWeight', 'bold', ...
    'FontSize', 12, ...
    'Color', [0 0.5 0]);

annotation('textbox', [row_label_x 0.091 0.035 0.03], ...
    'String', 'Blue', ...
    'EdgeColor', 'none', ...
    'HorizontalAlignment', 'center', ...
    'FontWeight', 'bold', ...
    'FontSize', 12, ...
    'Color', [0 0.2 0.9]);

% -----------------------------
% Add RGB image stacks under each arrow
% -----------------------------
for i = 1:numel(mat_files)

    % ---- read image for this RI ----
    img = read_RI_image(RI_prefixes{i});   % local helper function below

    % if grayscale, convert to 3-channel
    if ndims(img) == 2
        img = repmat(img, [1 1 3]);
    end

    % if horizontal, rotate to make vertical
    if size(img,2) > size(img,1)
        img = rot90(img);
    end

    % optional: resize to manageable size for display
    img = im2uint8(im2double(img));

    % ---- make channel-specific images ----
    Rimg = zeros(size(img), 'uint8');
    Gimg = zeros(size(img), 'uint8');
    Bimg = zeros(size(img), 'uint8');

    Rch = double(img(:,:,1));
    Gch = double(img(:,:,2));
    Bch = double(img(:,:,3));

    % ---- positions for the 3 stacked images ----
    x_shift = 0.02;   % try 0.01–0.03

    x_center = x_norm_all(i) + x_shift;

    % top row = Red
    posR = [x_center - img_w/2, 0.285, img_w, img_h];

    % middle row = Green
    posG = [x_center - img_w/2, 0.285 - img_h - gap_y, img_w, img_h];

    % bottom row = Blue
    posB = [x_center - img_w/2, 0.285 - 2*(img_h + gap_y), img_w, img_h];
      
    % ---- create axes and show images ----
    axR = axes('Position', posR);
    imagesc(axR, Rch);
    colormap jet;
    colorbar;
    axis(axR, 'image');
    axis(axR, 'off');
    title(axR, sprintf('RI %.4f', RI_values(i)), 'FontSize', 10, 'FontWeight', 'bold');

    axG = axes('Position', posG);
    imagesc(axG, Gch);
    colormap jet;
    colorbar;
    axis(axG, 'image');
    axis(axG, 'off');

    axB = axes('Position', posB);
    imagesc(axB, Bch);
    colormap jet;
    colorbar;
    axis(axB, 'image');
    axis(axB, 'off');
end


%% === Plot 6: Linear Fit with Error Bars and R^2 ===
%% === Plot 6: Linear Fit with Error Bars and Equation on Plot ===
figure('Color','w'); hold on;
err = sem_percent_original;
% error bars first
errorbar(RI_values, avg_percent, err, 'o', ...
    'Color', [0 1 1], ...
    'LineWidth', 1.5, ...
    'MarkerSize', 6, ...                 % smaller marker
    'MarkerFaceColor', 'w', ...
    'MarkerEdgeColor', [0 0 0], ...
    'CapSize', 8);

% fit line
plot(RI_values, fit_vals, '-r', 'LineWidth', 2);

xlabel('Refractive Index (RIU)');
ylabel('Intensity (%)');
title(sprintf('Linear Fit — %s Channel', upper(channel_set)));

legend('Data \pm error (original)', 'Linear Fit', 'Location', 'best');
grid on;
box on;

% -------- equation text near the line --------
m = p(1);
b = p(2);

eq_text = sprintf('y = %.2fx %+ .2f\nR^2 = %.4f', m, b, R2);

% choose a point near the line for text placement
x_txt = RI_values(4);
y_txt = polyval(p, x_txt) + 0.05 * range(avg_percent);

text(x_txt, y_txt, eq_text, ...
    'FontSize', 11, ...
    'BackgroundColor', 'w', ...
    'EdgeColor', 'k', ...
    'Margin', 6, ...
    'Color', 'k');

hold off;


%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%
avg_pixel = avg_intensities;   % mean pixel intensity per RI
err_pixel = sem_original;   % SEM from ORIGINAL (not flattened)

p_pixel = polyfit(RI_values, avg_pixel, 1);
fit_pixel = polyval(p_pixel, RI_values);

% R^2
SS_res = sum((avg_pixel - fit_pixel).^2);
SS_tot = sum((avg_pixel - mean(avg_pixel)).^2);
R2_pixel = 1 - SS_res/SS_tot;


%% === Display Summary ===
fprintf('\nFlattened average percentage responses (%s channel):\n', upper(channel_set));
for i = 1:numel(RI_values)
    fprintf('RI %.4f → %.4f %%\n', RI_values(i), avg_percent(i));
    fprintf('   Dominant modes used: ');
    fprintf('%.4f ', dominant_modes_all{i});
    fprintf('\n');
end

function img = read_RI_image(baseName)
    % tries common image extensions
    exts = {'.jpg', '.jpeg', '.png', '.tif', '.tiff', '.bmp'};
    found = false;
    
    for k = 1:numel(exts)
        fname = [baseName exts{k}];
        if exist(fname, 'file')
            img = imread(fname);
            found = true;
            return;
        end
    end

    error('Image file for %s not found. Expected e.g. %s.jpg', baseName, baseName);
end