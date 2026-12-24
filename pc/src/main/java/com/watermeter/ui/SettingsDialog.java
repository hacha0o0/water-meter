package com.watermeter.ui;

import com.watermeter.core.Prefs;
import com.watermeter.core.WaterParams;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PC 端参数设置窗口：对应 Android 版 SettingsActivity。
 */
public final class SettingsDialog extends JDialog {

    private record FieldSpec(String key, String label, String hint) {
    }

    private static final FieldSpec[] FIELDS = {
            new FieldSpec("userId", "用户ID", "userId"),
            new FieldSpec("balance", "余额（分）", "100000 = 1000.00 元"),
            new FieldSpec("prepay", "预消费（分）", "1000 = 10.00 元"),
            new FieldSpec("workMode", "工作模式", "32"),
            new FieldSpec("pulses", "脉冲系数", "脉冲/升"),
            new FieldSpec("waterVolume", "定额水量", "升"),
            new FieldSpec("unitPrice", "单价（分）", "400 = 4.00 元"),
            new FieldSpec("ladderPrice0", "阶梯价0（分）", ""),
            new FieldSpec("ladderPrice1", "阶梯价1（分）", ""),
            new FieldSpec("ladderWater0", "阶梯水量0", ""),
            new FieldSpec("ladderWater1", "阶梯水量1", ""),
            new FieldSpec("outTime", "超时（秒）", "16"),
            new FieldSpec("advMode", "广播数据模式", "0=含厂商ID 1=不含 2=原始前4字节")
    };

    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private final JLabel statusLabel = new JLabel(" ");

    public SettingsDialog(Frame owner) {
        super(owner, "参数设置", true);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.insets = new Insets(4, 4, 4, 12);
        GridBagConstraints fieldConstraints = new GridBagConstraints();
        fieldConstraints.gridx = 1;
        fieldConstraints.weightx = 1;
        fieldConstraints.fill = GridBagConstraints.HORIZONTAL;
        fieldConstraints.insets = new Insets(4, 0, 4, 4);

        int row = 0;
        for (FieldSpec spec : FIELDS) {
            labelConstraints.gridy = row;
            fieldConstraints.gridy = row;
            JLabel label = new JLabel(spec.label());
            form.add(label, labelConstraints);
            JTextField textField = new JTextField(18);
            if (!spec.hint().isEmpty()) {
                textField.setToolTipText(spec.hint());
            }
            fields.put(spec.key(), textField);
            form.add(textField, fieldConstraints);
            row++;
        }

        JScrollPane scrollPane = new JScrollPane(form);
        scrollPane.setPreferredSize(new Dimension(500, 520));
        scrollPane.setBorder(BorderFactory.createEmptyBorder());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton btnReset = new JButton("恢复默认");
        JButton btnCancel = new JButton("取消");
        JButton btnSave = new JButton("保存");
        buttons.add(btnReset);
        buttons.add(btnCancel);
        buttons.add(btnSave);

        JPanel south = new JPanel(new BorderLayout(8, 0));
        south.setBorder(BorderFactory.createEmptyBorder(0, 12, 12, 12));
        statusLabel.setForeground(new java.awt.Color(0x66, 0x66, 0x66));
        south.add(statusLabel, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout());
        content.add(scrollPane, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);

        btnSave.addActionListener(event -> save());
        btnCancel.addActionListener(event -> dispose());
        btnReset.addActionListener(event -> {
            Prefs.reset();
            fill(Prefs.load());
            statusLabel.setText("已恢复默认");
        });

        fill(Prefs.load());
        pack();
        setLocationRelativeTo(owner);
    }

    private void fill(WaterParams params) {
        fields.get("userId").setText(Integer.toString(params.userId()));
        fields.get("balance").setText(Integer.toString(params.balance()));
        fields.get("prepay").setText(Integer.toString(params.prepay()));
        fields.get("workMode").setText(Integer.toString(params.workMode()));
        fields.get("pulses").setText(Integer.toString(params.pulses()));
        fields.get("waterVolume").setText(Integer.toString(params.waterVolume()));
        fields.get("unitPrice").setText(Integer.toString(params.unitPrice()));
        fields.get("ladderPrice0").setText(Integer.toString(params.ladderPrice0()));
        fields.get("ladderPrice1").setText(Integer.toString(params.ladderPrice1()));
        fields.get("ladderWater0").setText(Integer.toString(params.ladderWater0()));
        fields.get("ladderWater1").setText(Integer.toString(params.ladderWater1()));
        fields.get("outTime").setText(Integer.toString(params.outTime()));
        fields.get("advMode").setText(Integer.toString(params.advMode()));
    }

    private void save() {
        WaterParams defaults = WaterParams.defaults();
        WaterParams params = new WaterParams(
                intOr("userId", defaults.userId()),
                intOr("balance", defaults.balance()),
                intOr("prepay", defaults.prepay()),
                intOr("workMode", defaults.workMode()),
                intOr("pulses", defaults.pulses()),
                intOr("waterVolume", defaults.waterVolume()),
                intOr("unitPrice", defaults.unitPrice()),
                intOr("ladderPrice0", defaults.ladderPrice0()),
                intOr("ladderPrice1", defaults.ladderPrice1()),
                intOr("ladderWater0", defaults.ladderWater0()),
                intOr("ladderWater1", defaults.ladderWater1()),
                intOr("outTime", defaults.outTime()),
                intOr("advMode", defaults.advMode())
        );
        if (!Prefs.save(params)) {
            JOptionPane.showMessageDialog(this, "参数保存失败，请检查用户目录是否可写。",
                    "保存失败", JOptionPane.ERROR_MESSAGE);
            return;
        }
        JOptionPane.showMessageDialog(this, "已保存", "参数设置",
                JOptionPane.INFORMATION_MESSAGE);
        dispose();
    }

    private int intOr(String key, int defaultValue) {
        String text = fields.get(key).getText();
        if (text == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
